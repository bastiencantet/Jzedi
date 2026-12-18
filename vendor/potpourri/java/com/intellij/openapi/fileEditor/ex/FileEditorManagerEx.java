package com.intellij.openapi.fileEditor.ex;

import com.intellij.diff.editor.DiffFileEditorProvider;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataProvider;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.fileEditor.impl.DefaultPlatformFileEditorProvider;
import com.intellij.openapi.fileEditor.impl.EditorWindow;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.fileEditor.impl.FileEditorOpenOptions;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWithoutContent;
import com.intellij.testFramework.LightVirtualFile;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.CancellationException;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

public class FileEditorManagerEx extends FileEditorManager implements Disposable {
    private record Tab(long identity, VirtualFile file, FileEditor editor, FileEditorProvider provider, boolean isPreview,
                       EditorTabPanel component, Document registeredDocument,
                       com.intellij.util.ui.UiScopeKt.Projection projection)
            implements FileEditorComposite {
        public List<FileEditor> getAllEditors() { return List.of(editor); }
        public List<FileEditorProvider> getAllProviders() { return List.of(provider); }
    }

    private record Candidate(FileEditorProvider provider, FileEditorPolicy policy, double weight) {}

    private static final Comparator<Candidate> PROVIDER_ORDER =
            Comparator.comparing(Candidate::policy).thenComparingDouble(Candidate::weight);

    private static final class EditorTabPanel extends JPanel implements DataProvider {
        private Project project;
        private VirtualFile file;
        private FileEditor editor;
        private JComponent editorComponent;
        private final JPanel header = strip(), footer = strip();

        private static JPanel strip() {
            var panel = new JPanel();
            panel.setLayout(new javax.swing.BoxLayout(panel, javax.swing.BoxLayout.Y_AXIS));
            return panel;
        }

        EditorTabPanel(Project project, VirtualFile file, FileEditor editor) {
            super(new BorderLayout());
            this.project = project;
            this.file = file;
            this.editor = editor;
            editorComponent = editor.getComponent();
            add(editorComponent, BorderLayout.CENTER);
        }

        @Override public Object getData(String id) {
            if (editor == null) return null;
            if (CommonDataKeys.PROJECT.is(id)) return project;
            if (CommonDataKeys.VIRTUAL_FILE.is(id)) return file;
            if (CommonDataKeys.VIRTUAL_FILE_ARRAY.is(id)) return new VirtualFile[]{file};
            if (PlatformCoreDataKeys.FILE_EDITOR.is(id)) return editor;
            if (editor instanceof TextEditor text && CommonDataKeys.EDITOR.is(id)) return text.getEditor();
            return null;
        }

        void close(com.intellij.util.ui.UiScopeKt.Projection projection) {
            if (projection != null) {
                // Capture the provider root before removing it from the wrapper.
                projection.retire(editorComponent);
            }
            for (var strip : List.of(header, footer)) {
                if (projection != null && strip.getParent() == this) projection.retire(strip);
                strip.removeAll();
            }
            editorComponent = null;
            editor = null;
            file = null;
            project = null;
            removeAll();
        }
    }

    private final com.intellij.openapi.application.Application owner =
            com.intellij.openapi.application.ApplicationManager.getApplication();
    private final Project project;
    private final List<Tab> tabs = new ArrayList<>();
    private volatile VirtualFile[] openFiles = VirtualFile.EMPTY_ARRAY;
    private Tab selected;
    private Tab requestedSelection;
    private long selectionRevision;
    private long nextEditorIdentity;

    private final EditorWindow editorWindow;
    private volatile boolean disposed;
    public static final Companion Companion = new Companion();

    public static final class Companion {
        private Companion() {}
        public FileEditorManagerEx getInstanceEx(Project project) { return FileEditorManagerEx.getInstanceEx(project); }
    }

    public FileEditorManagerEx(Project project) {
        this.project = project;
        editorWindow = new EditorWindow(this, project);
    }

    public static FileEditorManagerEx getInstanceEx(Project project) {
        return project.getService(FileEditorManagerEx.class);
    }

    @Override public Project getProject() { return project; }
    public boolean hasOpenedFile() { return hasOpenFiles(); }
    public int getWindowSplitCount() { return isDisposed() ? 0 : 1; }
    public boolean hasSplitOrUndockedWindows() { return false; }
    public java.util.Collection<VirtualFile> getSiblings(VirtualFile file) {
        return isFileOpen(file) ? List.of(getOpenFiles()) : List.of();
    }

    private boolean ownsProject() {
        if (isDisposed()) return false;
        // The protocol constructs window projects before their plugin loader exists.
        if (potpourri.WindowPool.isHostedProject(project))
            return potpourri.WindowPool.currentWindowProject() == project;
        return owner == com.intellij.openapi.application.ApplicationManager.getApplication();
    }

    @Override public FileEditorComposite getComposite(VirtualFile file) {
        if (ownsProject()) for (var tab : tabs) if (tab.file() == file) return tab;
        return null;
    }

    public FileEditorWithProvider getSelectedEditorWithProvider(VirtualFile file) {
        return getComposite(file) instanceof Tab tab ? pair(tab) : null;
    }

    public com.intellij.openapi.util.Pair<FileEditor[], FileEditorProvider[]> getEditorsWithProviders(VirtualFile file) {
        var entry = getSelectedEditorWithProvider(file);
        return entry == null ? com.intellij.openapi.util.Pair.create(new FileEditor[0], new FileEditorProvider[0])
                : com.intellij.openapi.util.Pair.create(new FileEditor[]{entry.getFileEditor()},
                        new FileEditorProvider[]{entry.getProvider()});
    }

    @Override public void setSelectedEditor(VirtualFile file, String providerId) {
        if (getComposite(file) instanceof Tab tab && tab.provider().getEditorTypeId().equals(providerId))
            requestEditorSelection(tab);
    }

    private static FileEditorWithProvider pair(Tab tab) {
        return tab == null ? null : new FileEditorWithProvider(tab.editor(), tab.provider());
    }

    private FileEditorProvider availableProvider(VirtualFile file) {
        if (file == null || !file.isValid() || file.isDirectory()) return null;
        var provider = chooseProvider(file);
        if (provider != null) return provider;
        if (ScratchPreviewProvider.INSTANCE.accept(project, file)) return ScratchPreviewProvider.INSTANCE;
        if (file instanceof LightVirtualFile text && !(file instanceof VirtualFileWithoutContent)
                && FileDocumentManagerImpl.registeredDocument(file) == null
                && text.getContent().length() <= 1024 * 1024 && text.getContent().toString().indexOf(0) < 0
                && com.intellij.openapi.fileEditor.impl.text.TextEditorProvider.getInstance().accept(project, file))
            return new com.intellij.openapi.fileEditor.impl.text.PsiAwareTextEditorProvider();
        return null;
    }

    @Override public boolean canOpenFile(VirtualFile file) {
        return ownsProject() && file != null && file.isValid() && (isFileOpen(file) || availableProvider(file) != null);
    }

    @Override public FileEditor[] openFile(VirtualFile file, boolean focus) {
        return openFileEditor(new OpenFileDescriptor(project, file), focus).toArray(FileEditor[]::new);
    }

    @Override public List<FileEditor> openFileEditor(FileEditorNavigatable target, boolean focus) {
        if (!ownsProject() || target.getFile() == null || !target.getFile().isValid()
                || target instanceof OpenFileDescriptor descriptor
                        && (descriptor.getProject() != project || !descriptor.canNavigateToSource())) return List.of();
        var options = new FileEditorOpenOptions(true, true, target.isUsePreviewTab(), focus, false, -1,
                false, null, true, false, null, 0, null);
        var result = openFile(target.getFile(), null, options).getAllEditors();
        if (target instanceof OpenFileDescriptor descriptor)
            for (var editor : result) if (editor instanceof TextEditor text) descriptor.navigateIn(text.getEditor());
        return result;
    }

    public boolean closeFileWithChecks(VirtualFile file, EditorWindow window) {
        checkWindow(window);
        if (!(getComposite(file) instanceof Tab tab) || tab.editor().isModified()) return false;
        closeFile(file);
        return true;
    }

    public void closeAllFiles() {
        if (ownsProject()) for (var file : getOpenFiles()) closeFile(file);
    }

    public void closeOpenedEditors() { closeAllFiles(); }

    @Override public void addTopComponent(FileEditor editor, JComponent component) { decorate(editor, component, true, true); }
    @Override public void removeTopComponent(FileEditor editor, JComponent component) { decorate(editor, component, true, false); }
    @Override public void addBottomComponent(FileEditor editor, JComponent component) { decorate(editor, component, false, true); }
    @Override public void removeBottomComponent(FileEditor editor, JComponent component) { decorate(editor, component, false, false); }

    private void decorate(FileEditor editor, JComponent component, boolean top, boolean add) {
        if (!ownsProject()) return;
        for (var tab : tabs) if (tab.editor() == editor) {
            var host = tab.component();
            var strip = top ? host.header : host.footer;
            if (add) {
                if (component.getParent() == strip) return;
                if (component.getParent() != null) throw new IllegalArgumentException("The decoration already has a parent");
                if (strip.getParent() == null) host.add(strip, top ? BorderLayout.NORTH : BorderLayout.SOUTH);
                strip.add(component);
            } else {
                if (component.getParent() != strip) return;
                if (tab.projection() != null) tab.projection().retire(component);
                strip.remove(component);
                if (strip.getComponentCount() == 0) host.remove(strip);
            }
            host.revalidate();
            host.repaint();
            potpourri.WindowPool.uiChangeNotifier().run();
            return;
        }
    }

    public boolean isDisposed() { return disposed || project.isDisposed(); }
    public EditorWindow getCurrentWindow() { return isDisposed() ? null : editorWindow; }
    public java.util.concurrent.CompletableFuture<EditorWindow> getActiveWindow() {
        return java.util.concurrent.CompletableFuture.completedFuture(getCurrentWindow());
    }
    public EditorWindow[] getWindows() {
        return isDisposed() ? new EditorWindow[0] : new EditorWindow[]{editorWindow};
    }
    public boolean isFileOpen(VirtualFile file) {
        for (var current : getOpenFiles()) if (current == file) return true;
        return false;
    }

    private void checkWindow(EditorWindow window) {
        if (window != null && window != editorWindow)
            throw new IllegalArgumentException("The tab group belongs to another file editor manager");
    }

    public EditorWindow getNextWindow(EditorWindow window) { checkWindow(window); return getCurrentWindow(); }
    public EditorWindow getPrevWindow(EditorWindow window) { checkWindow(window); return getCurrentWindow(); }
    public void setCurrentWindow(EditorWindow window) { checkWindow(window); }

    public void closeFile(VirtualFile file, EditorWindow window) {
        checkWindow(window);
        closeFile(file);
    }

    @Override public FileEditor[] getAllEditors() {
        return tabs.stream().map(Tab::editor).toArray(FileEditor[]::new);
    }

    @Override public VirtualFile[] getOpenFiles() {
        if (project.isDisposed()) return VirtualFile.EMPTY_ARRAY;
        return java.util.Arrays.stream(openFiles).filter(VirtualFile::isValid).toArray(VirtualFile[]::new);
    }

    private void updateOpenFiles() {
        openFiles = tabs.stream().map(Tab::file).toArray(VirtualFile[]::new);
    }

    /** Opaque identity of this open tab, scoped to this file editor manager. */
    public long editorTabIdentity(FileEditor editor) {
        for (var tab : tabs) {
            if (tab.editor() == editor) return tab.identity();
        }
        return 0;
    }

    public JComponent getTabComponent(FileEditor editor) {
        for (var tab : tabs) {
            if (tab.editor() == editor) return tab.component();
        }
        return null;
    }

    @Override public FileEditor getSelectedEditor() {
        return selected == null ? null : selected.editor();
    }

    @Override public VirtualFile[] getSelectedFiles() {
        return selected == null ? VirtualFile.EMPTY_ARRAY : new VirtualFile[]{selected.file()};
    }

    public FileEditorComposite openFile(VirtualFile file, EditorWindow window, FileEditorOpenOptions options) {
        checkWindow(window);
        if (!SwingUtilities.isEventDispatchThread() || !ownsProject())
            throw new IllegalStateException("File editor tabs require an active project on the event dispatch thread");
        for (Tab tab : tabs) {
            if (tab.file() == file) {
                if (options.selectAsCurrent) requestEditorSelection(tab);
                return tab;
            }
        }

        var provider = availableProvider(file);
        if (provider == null) throw new UnsupportedOperationException("No file editor provider for " + file.getName());
        Document registered = provider instanceof DefaultPlatformFileEditorProvider ? null : attachLightDocument(file);
        FileEditor editor = null;
        Tab tab;
        try {
            if (registered != null) {
                PsiDocumentManager.attachLightFile(project, registered, file);
                // Editor creation and selection run on the EDT. Providers can read the cached file immediately.
                PsiDocumentManager.getInstance(project).getPsiFile(registered);
            }
            editor = provider.createEditor(project, file);
            if (provider instanceof com.intellij.openapi.fileEditor.impl.text.PsiAwareTextEditorProvider
                    && editor instanceof TextEditor text && FileDocumentManagerImpl.registeredDocument(file) == text.getEditor().getDocument()) {
                registered = text.getEditor().getDocument();
                PsiDocumentManager.attachLightFile(project, registered, file);
            }
            editor.putUserData(FileEditor.FILE_KEY, file);
            var projection = potpourri.WindowPool.currentWindowProject() == project
                    ? potpourri.WindowPool.currentUiProjection() : null;
            nextEditorIdentity = Math.incrementExact(nextEditorIdentity);
            tab = new Tab(nextEditorIdentity, file, editor, provider, options.usePreviewTab,
                    new EditorTabPanel(project, file, editor),
                    registered != null ? registered : FileDocumentManagerImpl.registeredDocument(file), projection);
        } catch (RuntimeException | Error failure) {
            if (editor != null) {
                try { provider.disposeEditor(editor); }
                catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) failure.addSuppressed(cleanup);
                }
            }
            if (registered != null) PsiDocumentManager.detachLightFile(project, registered);
            if (registered != null && FileDocumentManagerImpl.registeredDocument(file) == registered)
                FileDocumentManagerImpl.unregisterDocument(file);
            throw failure;
        }
        tabs.add(options.index < 0 ? tabs.size() : Math.min(options.index, tabs.size()), tab);
        updateOpenFiles();
        if (options.selectAsCurrent) requestEditorSelection(tab);
        else if (selected == null) select(tab);
        if (options.requestFocus && editor.getPreferredFocusedComponent() != null)
            editor.getPreferredFocusedComponent().requestFocusInWindow();
        var publisher = project.getMessageBus().syncPublisher(FileEditorManagerListener.FILE_EDITOR_MANAGER);
        if (tabs.contains(tab)) publisher.fileOpenedSync(this, file, List.of(pair(tab)));
        if (tabs.contains(tab)) publisher.fileOpened(this, file);
        potpourri.WindowPool.uiChangeNotifier().run();
        return tab;
    }

    private static Document attachLightDocument(VirtualFile file) {
        if (!(file instanceof LightVirtualFile source) || file instanceof VirtualFileWithoutContent
                || file.getFileType().isBinary() || !file.isWritable()
                || FileDocumentManager.getInstance().getCachedDocument(file) != null) return null;
        var text = source.getContent().toString();
        if (text.indexOf(0) >= 0) throw new IllegalArgumentException("Expected an in-memory text document");
        var document = EditorFactory.getInstance().createDocument(text);
        FileDocumentManagerImpl.registerDocument(document, file);
        return document;
    }

    private FileEditorProvider chooseProvider(VirtualFile file) {
        var candidates = new ArrayList<Candidate>();
        if (DiffFileEditorProvider.INSTANCE.accept(project, file)) {
            var diff = DiffFileEditorProvider.INSTANCE;
            candidates.add(new Candidate(diff, diff.getPolicy(), Double.MAX_VALUE));
        }
        boolean dumb = DumbService.isDumb(project);
        for (var provider : FileEditorProvider.EP_FILE_EDITOR_PROVIDER.getExtensionList()) {
            try {
                if (dumb && !provider.isDumbAware()) continue;
                boolean accepted = provider.acceptRequiresReadAction()
                        ? ReadAction.compute(() -> provider.accept(project, file))
                        : provider.accept(project, file);
                if (accepted) {
                    var policy = java.util.Objects.requireNonNull(provider.getPolicy());
                    double weight = provider instanceof WeighedFileEditorProvider weighed
                            ? weighed.getWeight() : Double.MAX_VALUE;
                    candidates.add(new Candidate(provider, policy, weight));
                }
            } catch (CancellationException cancelled) {
                throw cancelled;
            } catch (RuntimeException | LinkageError failure) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                        "File editor provider failed: " + provider.getClass().getName(), failure);
            }
        }
        boolean hideDefault = candidates.stream().anyMatch(candidate -> candidate.policy() == FileEditorPolicy.HIDE_DEFAULT_EDITOR);
        boolean hideOther = candidates.stream().anyMatch(candidate -> candidate.policy() == FileEditorPolicy.HIDE_OTHER_EDITORS);
        return candidates.stream()
                .filter(candidate -> !hideDefault || !(candidate.provider() instanceof DefaultPlatformFileEditorProvider))
                .filter(candidate -> !hideOther || candidate.policy() == FileEditorPolicy.HIDE_OTHER_EDITORS)
                .min(PROVIDER_ORDER).map(Candidate::provider).orElse(null);
    }

    private void requestEditorSelection(Tab tab) {
        select(tab);
        if (selected == tab) {
            requestedSelection = tab;
            selectionRevision = Math.incrementExact(selectionRevision);
            potpourri.WindowPool.uiChangeNotifier().run();
        }
    }

    /** Explicit selection requests, including reopening the already selected editor. */
    public long selectionRevision(FileEditor editor) {
        return requestedSelection != null && requestedSelection.editor() == editor ? selectionRevision : 0;
    }

    public void closeEditor(FileEditor editor) {
        for (var tab : tabs) {
            if (tab.editor() == editor) {
                closeFile(tab.file());
                return;
            }
        }
    }

    private void select(Tab next) {
        if (selected == next) return;
        var previous = selected;
        if (previous != null) previous.editor().deselectNotify();
        selected = next;
        if (next != null) next.editor().selectNotify();
        if (selected == next && !isDisposed()) {
            var event = new FileEditorManagerEvent(this, pair(previous), pair(next));
            project.getMessageBus().syncPublisher(FileEditorManagerListener.FILE_EDITOR_MANAGER).selectionChanged(event);
        }
    }

    @Override public void closeFile(VirtualFile file) {
        for (int i = 0; i < tabs.size(); i++) {
            Tab tab = tabs.get(i);
            if (tab.file() != file) continue;
            var document = tab.registeredDocument();
            tabs.remove(i);
            updateOpenFiles();
            if (requestedSelection == tab) requestedSelection = null;
            try {
                if (selected == tab) {
                    var next = tabs.isEmpty() ? null : tabs.get(Math.min(i, tabs.size() - 1));
                    try { select(next); }
                    finally { if (selected == tab) selected = next; }
                }
                project.getMessageBus().syncPublisher(FileEditorManagerListener.FILE_EDITOR_MANAGER).fileClosed(this, file);
            } finally {
                try {
                    try {
                        tab.component().close(tab.projection());
                    } finally {
                        var notifications = com.intellij.ui.EditorNotifications.getInstance(project);
                        if (tab.projection() == null) notifications.editorClosed(tab.editor());
                        else notifications.editorClosed(tab.editor(), tab.projection()::retire);
                    }
                } finally {
                    try {
                        tab.provider().disposeEditor(tab.editor());
                    } finally {
                        if (document != null) {
                            try {
                                com.intellij.openapi.command.undo.UndoManager.detachedEditorClosed(project, tab.editor(), document);
                            } finally {
                                PsiDocumentManager.detachLightFile(project, document);
                                if (FileDocumentManagerImpl.registeredDocument(file) == document
                                        && tabs.stream().noneMatch(other -> other.file() == file)) {
                                    FileDocumentManagerImpl.unregisterDocument(file);
                                }
                            }
                        }
                        potpourri.WindowPool.uiChangeNotifier().run();
                    }
                }
            }
            return;
        }
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        disconnectListeners();
        while (!tabs.isEmpty()) closeFile(tabs.get(tabs.size() - 1).file());
    }
}

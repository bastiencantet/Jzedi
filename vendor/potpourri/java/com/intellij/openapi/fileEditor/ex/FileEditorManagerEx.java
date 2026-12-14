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

public final class FileEditorManagerEx extends FileEditorManager implements Disposable {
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
            editorComponent = null;
            editor = null;
            file = null;
            project = null;
            removeAll();
        }
    }

    private final Project project;
    private final List<Tab> tabs = new ArrayList<>();
    private volatile VirtualFile[] openFiles = VirtualFile.EMPTY_ARRAY;
    private Tab selected;
    private Tab requestedSelection;
    private long selectionRevision;
    private long nextEditorIdentity;

    public FileEditorManagerEx(Project project) { this.project = project; }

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
        if (!SwingUtilities.isEventDispatchThread() || window != null || project.isDisposed())
            throw new IllegalStateException("File editor tabs require an active project on the event dispatch thread");
        for (Tab tab : tabs) {
            if (tab.file() == file) {
                if (options.selectAsCurrent) requestEditorSelection(tab);
                return tab;
            }
        }

        var provider = chooseProvider(file);
        if (provider == null && ScratchPreviewProvider.INSTANCE.accept(project, file))
            provider = ScratchPreviewProvider.INSTANCE;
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
        project.getMessageBus().syncPublisher(FileEditorManagerListener.FILE_EDITOR_MANAGER).fileOpened(this, file);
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
        if (selected != null) selected.editor().deselectNotify();
        selected = next;
        if (next != null) next.editor().selectNotify();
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
        while (!tabs.isEmpty()) closeFile(tabs.get(tabs.size() - 1).file());
    }
}

package com.intellij.openapi.fileEditor.ex;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.fileEditor.impl.EditorWindow;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.fileEditor.impl.FileEditorOpenOptions;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

public final class FileEditorManagerEx extends FileEditorManager implements Disposable {
    private record Tab(VirtualFile file, FileEditor editor, FileEditorProvider provider, boolean isPreview)
            implements FileEditorComposite {
        public List<FileEditor> getAllEditors() { return List.of(editor); }
        public List<FileEditorProvider> getAllProviders() { return List.of(provider); }
    }

    private final Project project;
    private final List<Tab> tabs = new ArrayList<>();
    private Tab selected;

    public FileEditorManagerEx(Project project) { this.project = project; }

    @Override public FileEditor[] getAllEditors() {
        return tabs.stream().map(Tab::editor).toArray(FileEditor[]::new);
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
                if (options.selectAsCurrent) select(tab);
                return tab;
            }
        }

        var provider = FileEditorProvider.EP_FILE_EDITOR_PROVIDER.findFirstSafe(value -> value.accept(project, file));
        if (provider == null && ScratchPreviewProvider.INSTANCE.accept(project, file))
            provider = ScratchPreviewProvider.INSTANCE;
        if (provider == null) throw new UnsupportedOperationException("No file editor provider for " + file.getName());
        var editor = provider.createEditor(project, file);
        editor.putUserData(FileEditor.FILE_KEY, file);
        var tab = new Tab(file, editor, provider, options.usePreviewTab);
        tabs.add(options.index < 0 ? tabs.size() : Math.min(options.index, tabs.size()), tab);
        if (options.selectAsCurrent || selected == null) select(tab);
        if (options.requestFocus && editor.getPreferredFocusedComponent() != null)
            editor.getPreferredFocusedComponent().requestFocusInWindow();
        project.getMessageBus().syncPublisher(FileEditorManagerListener.FILE_EDITOR_MANAGER).fileOpened(this, file);
        potpourri.WindowPool.uiChangeNotifier().run();
        return tab;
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
            tabs.remove(i);
            if (selected == tab) select(tabs.isEmpty() ? null : tabs.get(Math.min(i, tabs.size() - 1)));
            try {
                project.getMessageBus().syncPublisher(FileEditorManagerListener.FILE_EDITOR_MANAGER).fileClosed(this, file);
            } finally {
                com.intellij.ui.EditorNotifications.getInstance(project).editorClosed(tab.editor());
                FileDocumentManagerImpl.unregisterDocument(file);
                tab.provider().disposeEditor(tab.editor());
                potpourri.WindowPool.uiChangeNotifier().run();
            }
            return;
        }
    }

    @Override public void dispose() {
        while (!tabs.isEmpty()) closeFile(tabs.get(tabs.size() - 1).file());
    }
}

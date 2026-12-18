package com.intellij.openapi.fileEditor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.util.Key;
import com.intellij.util.messages.MessageBusConnection;
import java.awt.Color;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public abstract class FileEditorManager {
    public static final Key<Boolean> USE_CURRENT_WINDOW = Key.create("OpenFile.searchForOpen");
    public static final Key<Boolean> SEPARATOR_DISABLED = Key.create("FileEditorSeparatorDisabled");
    public static final Key<Border> SEPARATOR_BORDER = Key.create("FileEditorSeparatorBorder");
    public static final Key<Color> SEPARATOR_COLOR = Key.create("FileEditorSeparatorColor");
    private final Map<FileEditorManagerListener, MessageBusConnection> listeners = new IdentityHashMap<>();
    public static final Companion Companion = new Companion();
    public static final class Companion {
        public FileEditorManager getInstance(Project project) { return FileEditorManager.getInstance(project); }
    }

    public static FileEditorManager getInstance(Project project) {
        return project.getService(FileEditorManagerEx.class);
    }

    public abstract FileEditor[] getAllEditors();
    public abstract FileEditor getSelectedEditor();

    public VirtualFile[] getOpenFiles() {
        return java.util.Arrays.stream(getAllEditors()).map(FileEditor::getFile)
                .filter(file -> file != null && file.isValid()).distinct().toArray(VirtualFile[]::new);
    }
    public abstract VirtualFile[] getSelectedFiles();

    public FileEditor[] getSelectedEditors() {
        var editor = getSelectedEditor();
        return editor == null ? new FileEditor[0] : new FileEditor[]{editor};
    }

    public FileEditor[] getEditors(VirtualFile file) {
        if (file == null) return new FileEditor[0];
        return java.util.Arrays.stream(getAllEditors()).filter(editor -> editor.getFile() == file)
                .toArray(FileEditor[]::new);
    }

    public FileEditor getSelectedEditor(VirtualFile file) {
        var editors = getEditors(file);
        return editors.length == 0 ? null : editors[0];
    }

    public Editor getSelectedTextEditor() {
        return getSelectedEditor() instanceof TextEditor text ? text.getEditor() : null;
    }

    public abstract Project getProject();
    public abstract boolean canOpenFile(VirtualFile file);
    public abstract FileEditorComposite getComposite(VirtualFile file);
    public abstract boolean isFileOpen(VirtualFile file);
    public abstract FileEditor[] openFile(VirtualFile file, boolean focus);
    public abstract List<FileEditor> openFileEditor(FileEditorNavigatable target, boolean focus);
    public abstract void closeFile(VirtualFile file);
    public abstract void setSelectedEditor(VirtualFile file, String providerId);
    public abstract void addTopComponent(FileEditor editor, JComponent component);
    public abstract void removeTopComponent(FileEditor editor, JComponent component);
    public abstract void addBottomComponent(FileEditor editor, JComponent component);
    public abstract void removeBottomComponent(FileEditor editor, JComponent component);

    public void requestOpenFile(VirtualFile file) {
        var owner = getProject();
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!owner.isDisposed() && canOpenFile(file)) openFile(file, true);
        });
    }

    public List<FileEditor> openFile(VirtualFile file) { return List.of(openFile(file, false)); }

    public FileEditor[] openFile(VirtualFile file, boolean focus, boolean searchForOpen) {
        // A hosted project has one tab group, so an open file always resolves to its existing tab.
        return openFile(file, focus);
    }

    public final List<FileEditor> openEditor(OpenFileDescriptor descriptor, boolean focus) {
        return openFileEditor(descriptor, focus);
    }

    public Editor openTextEditor(OpenFileDescriptor descriptor, boolean focus) {
        for (var candidate : openEditor(descriptor, focus))
            if (candidate instanceof TextEditor text) return text.getEditor();
        return null;
    }

    public void navigateToTextEditor(OpenFileDescriptor target, boolean focus) { openTextEditor(target, focus); }
    public Editor getSelectedTextEditor(boolean includeNonTextEditors) { return getSelectedTextEditor(); }
    public Editor[] getSelectedTextEditorWithRemotes() {
        var editor = getSelectedTextEditor();
        return editor == null ? new Editor[0] : new Editor[] {editor};
    }
    public boolean isFileOpenWithRemotes(VirtualFile file) { return isFileOpen(file); }
    public List<VirtualFile> getOpenFilesWithRemotes() { return List.of(getOpenFiles()); }
    public boolean hasOpenFiles() { return getOpenFiles().length != 0; }
    public VirtualFile getCurrentFile() {
        var files = getSelectedFiles();
        return files.length == 0 ? null : files[0];
    }
    public Collection<FileEditor> getSelectedEditorWithRemotes() { return List.of(getSelectedEditors()); }
    public List<FileEditor> getEditorList(VirtualFile file) { return List.of(getEditors(file)); }
    public FileEditor[] getAllEditors(VirtualFile file) { return getEditors(file); }
    public List<FileEditor> getAllEditorList(VirtualFile file) { return List.of(getAllEditors(file)); }

    public synchronized void addFileEditorManagerListener(FileEditorManagerListener listener) {
        listeners.computeIfAbsent(listener, value -> {
            var connection = getProject().getMessageBus().connect();
            connection.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, value);
            return connection;
        });
    }

    public synchronized void removeFileEditorManagerListener(FileEditorManagerListener listener) {
        var connection = listeners.remove(listener);
        if (connection != null) connection.disconnect();
    }

    protected final synchronized void disconnectListeners() {
        for (var connection : listeners.values()) connection.disconnect();
        listeners.clear();
    }

    public void runWhenLoaded(Editor editor, Runnable callback) {
        if (editor == null || editor.isDisposed() || editor.getProject() != getProject() || getProject().isDisposed()) return;
        if (SwingUtilities.isEventDispatchThread()) callback.run();
        else ApplicationManager.getApplication().invokeLater(() -> {
            if (!editor.isDisposed() && !getProject().isDisposed()) callback.run();
        });
    }

    public FileEditor getFocusedEditor() {
        var focus = com.intellij.openapi.wm.IdeFocusManager.getInstance(getProject());
        for (var editor : getAllEditors())
            if (focus.getFocusedDescendantFor(editor.getComponent()) != null) return editor;
        return null;
    }

    public void updateFilePresentation(VirtualFile file) {
        if (isFileOpen(file)) potpourri.WindowPool.uiChangeNotifier().run();
    }

    public void updateFileColor(VirtualFile file) { updateFilePresentation(file); }
}

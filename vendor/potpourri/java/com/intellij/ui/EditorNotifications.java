package com.intellij.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import potpourri.WindowPool;

/** Notification components for editor tabs owned by the current project window. */
public final class EditorNotifications {
    private final Project project;
    private final Map<FileEditor, List<JComponent>> panels = new IdentityHashMap<>();
    private long revision;

    private EditorNotifications(Project project) { this.project = project; }

    public static EditorNotifications getInstance(Project project) {
        return project.getService(EditorNotifications.class);
    }

    public void updateNotifications(VirtualFile file) {
        refresh(editor -> editor.getFile() == file);
    }

    public void scheduleUpdateNotifications(TextEditor editor) {
        ApplicationManager.getApplication().invokeLater(() -> refresh(item -> item == editor));
    }

    public void updateAllNotifications() { refresh(editor -> true); }

    private void refresh(java.util.function.Predicate<FileEditor> changed) {
        Runnable refresh = () -> {
            if (project.isDisposed()) return;
            revision++;
            panels.keySet().removeIf(changed);
            WindowPool.uiChangeNotifier().run();
        };
        if (SwingUtilities.isEventDispatchThread()) refresh.run();
        else ApplicationManager.getApplication().invokeLater(refresh);
    }

    public List<JComponent> getPanels(FileEditor editor) {
        ApplicationManager.getApplication().assertIsDispatchThread();
        var existing = panels.get(editor);
        if (existing != null) return existing;
        long started = revision;
        var collected = collect(editor);
        if (started == revision && editor.isValid()) panels.put(editor, collected);
        return collected;
    }

    public void editorClosed(FileEditor editor) {
        panels.remove(editor);
    }

    public void editorClosed(FileEditor editor, java.util.function.Consumer<JComponent> retire) {
        var cached = panels.remove(editor);
        if (cached != null) cached.forEach(retire);
    }

    private List<JComponent> collect(FileEditor editor) {
        var file = editor.getFile();
        if (file == null || !file.isValid() || project.isDisposed()) return List.of();
        var result = new ArrayList<JComponent>();
        for (var provider : EditorNotificationProvider.EP_NAME.getExtensionList()) {
            try {
                var factory = ReadAction.compute(() -> provider.collectNotificationData(project, file));
                var panel = factory == null ? null : factory.apply(editor);
                if (panel != null) result.add(panel);
            } catch (RuntimeException | LinkageError failure) {
                WindowPool.reportLoggedError("Editor notification provider failed", failure);
            }
        }
        return List.copyOf(result);
    }
}

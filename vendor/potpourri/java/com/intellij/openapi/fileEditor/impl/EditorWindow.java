package com.intellij.openapi.fileEditor.impl;

import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.List;
import java.util.Objects;

/** The single tab group owned by a hosted file editor manager. */
public final class EditorWindow {
    private final FileEditorManagerEx manager;
    private final Project project;

    public EditorWindow(FileEditorManagerEx manager, Project project) {
        this.manager = Objects.requireNonNull(manager);
        this.project = Objects.requireNonNull(project);
    }

    public boolean isDisposed() { return project.isDisposed() || manager.isDisposed(); }
    public VirtualFile[] getFiles() { return isDisposed() ? VirtualFile.EMPTY_ARRAY : manager.getOpenFiles(); }
    public List<VirtualFile> getFileList() { return List.of(getFiles()); }
    public VirtualFile getSelectedFile() {
        var selected = isDisposed() ? VirtualFile.EMPTY_ARRAY : manager.getSelectedFiles();
        return selected.length == 0 ? null : selected[0];
    }
    public boolean isFileOpen(VirtualFile file) { return !isDisposed() && manager.isFileOpen(file); }

    public void closeFile(VirtualFile file) { closeFile(file, true); }
    public void closeFile(VirtualFile file, boolean transferFocus) { closeFile(file, true, transferFocus); }
    public void closeFile(VirtualFile file, boolean disposeIfNeeded, boolean transferFocus) {
        if (isFileOpen(file)) manager.closeFile(file, this);
    }

    public static void closeFile$default(EditorWindow window, VirtualFile file, boolean transferFocus,
                                         int mask, Object marker) {
        window.closeFile(file, (mask & 2) != 0 || transferFocus);
    }

    public static void closeFile$default(EditorWindow window, VirtualFile file, boolean disposeIfNeeded,
                                         boolean transferFocus, int mask, Object marker) {
        window.closeFile(file, (mask & 2) != 0 || disposeIfNeeded, (mask & 4) != 0 || transferFocus);
    }
}

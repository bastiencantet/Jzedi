package com.intellij.openapi.fileEditor;

import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.fileEditor.impl.FileEditorOpenOptions;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public class OpenFileDescriptor {
    private final Project project;
    private final VirtualFile file;

    public OpenFileDescriptor(Project project, VirtualFile file) {
        this.project = project;
        this.file = file;
    }

    public boolean navigateInEditor(Project target, boolean focus) {
        if (project != target || project.isDisposed()) return false;
        if (!(FileEditorManager.getInstance(target) instanceof FileEditorManagerEx editors)) return false;
        var options = new FileEditorOpenOptions(true, true, false, focus, false, -1,
                false, null, true, false, null, 0, null);
        editors.openFile(file, null, options);
        return true;
    }
}

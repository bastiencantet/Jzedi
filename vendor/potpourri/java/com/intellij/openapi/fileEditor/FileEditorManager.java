package com.intellij.openapi.fileEditor;

import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public abstract class FileEditorManager {
    public static FileEditorManager getInstance(Project project) {
        return project.getService(FileEditorManagerEx.class);
    }

    public abstract FileEditor[] getAllEditors();
    public abstract void closeFile(VirtualFile file);
}

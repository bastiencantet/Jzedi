package com.intellij.openapi.fileEditor;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public abstract class FileEditorManager {
    public static final Companion Companion = new Companion();
    public static final class Companion {
        public FileEditorManager getInstance(Project project) { return FileEditorManager.getInstance(project); }
    }

    public static FileEditorManager getInstance(Project project) {
        return project.getService(FileEditorManagerEx.class);
    }

    public abstract FileEditor[] getAllEditors();
    public abstract FileEditor getSelectedEditor();
    public abstract VirtualFile[] getSelectedFiles();

    public Editor getSelectedTextEditor() {
        return getSelectedEditor() instanceof TextEditor text ? text.getEditor() : null;
    }

    public abstract void closeFile(VirtualFile file);
}

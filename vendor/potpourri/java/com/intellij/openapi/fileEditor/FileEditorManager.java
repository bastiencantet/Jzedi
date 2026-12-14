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

    public abstract void closeFile(VirtualFile file);
}

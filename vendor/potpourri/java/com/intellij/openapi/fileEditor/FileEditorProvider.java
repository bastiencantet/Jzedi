package com.intellij.openapi.fileEditor;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;

public interface FileEditorProvider {
    ExtensionPointName<FileEditorProvider> EP_FILE_EDITOR_PROVIDER =
            new ExtensionPointName<>("com.intellij.fileEditorProvider");

    boolean accept(Project project, VirtualFile file);
    FileEditor createEditor(Project project, VirtualFile file);
    String getEditorTypeId();
    FileEditorPolicy getPolicy();

    default void disposeEditor(FileEditor editor) { Disposer.dispose(editor); }
}

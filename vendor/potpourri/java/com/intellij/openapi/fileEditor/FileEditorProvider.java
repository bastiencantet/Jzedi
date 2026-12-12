package com.intellij.openapi.fileEditor;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import org.jdom.Element;

public interface FileEditorProvider extends PossiblyDumbAware {
    ExtensionPointName<FileEditorProvider> EP_FILE_EDITOR_PROVIDER =
            new ExtensionPointName<>("com.intellij.fileEditorProvider");

    boolean accept(Project project, VirtualFile file);
    default boolean acceptRequiresReadAction() { return true; }
    FileEditor createEditor(Project project, VirtualFile file);
    String getEditorTypeId();
    FileEditorPolicy getPolicy();

    default FileEditorState readState(Element source, Project project, VirtualFile file) {
        return FileEditorState.INSTANCE;
    }

    default void writeState(FileEditorState state, Project project, Element target) {}

    default void disposeEditor(FileEditor editor) { Disposer.dispose(editor); }
}

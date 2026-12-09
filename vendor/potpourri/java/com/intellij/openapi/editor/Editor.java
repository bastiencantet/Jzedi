package com.intellij.openapi.editor;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.VirtualFile;

public interface Editor extends UserDataHolder {
    Document getDocument();
    Project getProject();
    VirtualFile getVirtualFile();
    CaretModel getCaretModel();
    SelectionModel getSelectionModel();
    default boolean isViewer() { return true; }
    default boolean isDisposed() { return false; }
}

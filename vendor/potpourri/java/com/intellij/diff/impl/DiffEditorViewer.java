package com.intellij.diff.impl;

import com.intellij.diff.DiffContext;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorState;
import com.intellij.openapi.fileEditor.FileEditorStateLevel;
import com.intellij.openapi.util.CheckedDisposable;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.List;
import javax.swing.JComponent;

public interface DiffEditorViewer {
    CheckedDisposable getDisposable();
    DiffContext getContext();
    JComponent getComponent();
    JComponent getPreferredFocusedComponent();
    default List<VirtualFile> getFilesToRefresh() { return List.of(); }
    default List<Editor> getEmbeddedEditors() { return List.of(); }
    void fireProcessorActivated();
    void addListener(DiffEditorViewerListener listener, Disposable parentDisposable);
    void setToolbarVerticalSizeReferent(JComponent referent);
    default FileEditorState getState(FileEditorStateLevel level) { return FileEditorState.INSTANCE; }
    default void setState(FileEditorState state) {}
}

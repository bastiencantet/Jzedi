package com.intellij.openapi.fileEditor;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.VirtualFile;
import java.beans.PropertyChangeListener;
import javax.swing.JComponent;

public interface FileEditor extends UserDataHolder, Disposable {
    String PROP_MODIFIED = "modified";
    String PROP_VALID = "valid";
    Key<VirtualFile> FILE_KEY = Key.create("FILE_KEY");

    JComponent getComponent();
    JComponent getPreferredFocusedComponent();
    String getName();
    default FileEditorState getState(FileEditorStateLevel level) { return FileEditorState.INSTANCE; }
    default void setState(FileEditorState state) {}
    default void setState(FileEditorState state, boolean exactState) { setState(state); }
    boolean isModified();
    boolean isValid();
    default void selectNotify() {}
    default void deselectNotify() {}
    void addPropertyChangeListener(PropertyChangeListener listener);
    void removePropertyChangeListener(PropertyChangeListener listener);
    default com.intellij.ide.structureView.StructureViewBuilder getStructureViewBuilder() {
        if (!(this instanceof TextEditor text)) return null;
        var editor = text.getEditor();
        var project = editor.getProject();
        if (project == null || project.isDisposed() || editor.isDisposed()) return null;
        var psi = com.intellij.psi.PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
        return psi != null ? com.intellij.lang.LanguageStructureViewBuilder.getInstance().getStructureViewBuilder(psi)
                : com.intellij.ide.structureView.StructureViewBuilder.getProvider().getStructureViewBuilder(
                        getFile() == null ? null : getFile().getFileType(), getFile(), project);
    }
    default VirtualFile getFile() { return FILE_KEY.get(this); }
}

package com.intellij.openapi.fileEditor.impl.text;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorPolicy;
import com.intellij.openapi.fileEditor.FileEditorProvider;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import java.beans.PropertyChangeListener;
import javax.swing.JComponent;

/** Hosts detached, in-memory text editor previews for window contributions. */
public class PsiAwareTextEditorProvider implements FileEditorProvider {
    @Override public boolean accept(Project project, VirtualFile file) { return file instanceof LightVirtualFile; }

    @Override public FileEditor createEditor(Project project, VirtualFile file) {
        if (!(file instanceof LightVirtualFile content))
            throw new IllegalArgumentException("Expected an in-memory editor preview");
        return new Preview(project, content);
    }

    @Override public String getEditorTypeId() { return "text-editor"; }
    @Override public FileEditorPolicy getPolicy() { return FileEditorPolicy.NONE; }

    private static final class Preview extends UserDataHolderBase implements TextEditor {
        private final LightVirtualFile file;
        private final Editor editor;

        Preview(Project project, LightVirtualFile file) {
            var factory = EditorFactory.getInstance();
            this.file = file;
            editor = factory.createViewer(factory.createDocument(file.getContent()), project);
            FileDocumentManagerImpl.registerDocument(editor.getDocument(), file);
        }

        @Override public Editor getEditor() { return editor; }
        @Override public VirtualFile getFile() { return file; }
        @Override public JComponent getComponent() { return editor.getComponent(); }
        @Override public JComponent getPreferredFocusedComponent() { return editor.getContentComponent(); }
        @Override public String getName() { return file.getName(); }
        @Override public boolean isModified() { return !editor.getDocument().getText().contentEquals(file.getContent()); }
        @Override public boolean isValid() { return !editor.isDisposed() && file.isValid(); }
        @Override public void addPropertyChangeListener(PropertyChangeListener listener) {}
        @Override public void removePropertyChangeListener(PropertyChangeListener listener) {}

        @Override public void dispose() {
            if (FileDocumentManagerImpl.registeredDocument(file) == editor.getDocument())
                FileDocumentManagerImpl.unregisterDocument(file);
            EditorFactory.getInstance().releaseEditor(editor);
        }
    }
}

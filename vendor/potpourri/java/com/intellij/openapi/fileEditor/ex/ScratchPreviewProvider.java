package com.intellij.openapi.fileEditor.ex;

import com.intellij.ide.scratch.ScratchFileService.ScratchFile;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorPolicy;
import com.intellij.openapi.fileEditor.FileEditorProvider;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import java.beans.PropertyChangeListener;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

final class ScratchPreviewProvider implements FileEditorProvider {
    static final ScratchPreviewProvider INSTANCE = new ScratchPreviewProvider();

    public boolean accept(Project project, VirtualFile file) { return file instanceof ScratchFile; }
    public FileEditor createEditor(Project project, VirtualFile file) { return new Preview((ScratchFile) file); }
    public FileEditorPolicy getPolicy() { return FileEditorPolicy.NONE; }
    public String getEditorTypeId() { return "bridge.scratch.preview"; }

    private static final class Preview extends UserDataHolderBase implements FileEditor {
        private final ScratchFile file;
        private final JTextArea text = new JTextArea();
        private final JScrollPane scroll = new JScrollPane(text);
        private long revision = -1;
        private boolean disposed;

        Preview(ScratchFile file) {
            this.file = file;
            text.setEditable(false);
        }

        public JComponent getComponent() {
            if (revision != file.getModificationStamp()) {
                text.setText(file.getContent().toString());
                revision = file.getModificationStamp();
            }
            return scroll;
        }
        public JComponent getPreferredFocusedComponent() { return text; }
        public String getName() { return file.getName(); }
        public boolean isModified() { return false; }
        public boolean isValid() { return !disposed; }
        public void addPropertyChangeListener(PropertyChangeListener listener) {}
        public void removePropertyChangeListener(PropertyChangeListener listener) {}
        public void dispose() { disposed = true; text.setText(""); }
    }
}

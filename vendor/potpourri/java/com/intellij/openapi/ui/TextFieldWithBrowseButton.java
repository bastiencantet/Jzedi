package com.intellij.openapi.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import java.io.File;
import java.util.function.Function;
import com.intellij.ui.components.JBTextField;
import java.awt.BorderLayout;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionListener;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentListener;

public class TextFieldWithBrowseButton extends JPanel implements Disposable {
    private final JTextField text;
    private final JButton browse = new JButton("Browse…");
    private record Registration(javax.swing.text.Document document, DocumentListener listener) {}
    private final java.util.List<Registration> documentListeners = new java.util.ArrayList<>();
    private boolean disposed;
    private ActionListener chooserListener;

    public TextFieldWithBrowseButton() { this(new JBTextField(), null, null); }
    public TextFieldWithBrowseButton(JTextField field) { this(field, null, null); }
    public TextFieldWithBrowseButton(ActionListener listener, Disposable parent) {
        this(new JBTextField(), listener, parent);
    }

    public TextFieldWithBrowseButton(JTextField field, ActionListener listener, Disposable parent) {
        super(new BorderLayout());
        text = field;
        add(text, BorderLayout.CENTER);
        add(browse, BorderLayout.LINE_END);
        browse.setEnabled(listener != null && !GraphicsEnvironment.isHeadless());
        if (listener != null) browse.addActionListener(listener);
        if (parent != null) Disposer.register(parent, this);
    }

    public JTextField getTextField() { return text; }
    public JTextField getChildComponent() { return text; }
    public String getText() { return text.getText(); }
    public void setText(String value) { text.setText(value); }
    public boolean isEditable() { return text.isEditable(); }
    public void setEditable(boolean editable) { text.setEditable(editable); }
    public void addDocumentListener(DocumentListener listener) {
        if (disposed) return;
        var document = text.getDocument();
        document.addDocumentListener(listener);
        documentListeners.add(new Registration(document, listener));
    }

    public void addBrowseFolderListener(Project project, FileChooserDescriptor descriptor) {
        addBrowseFolderListener(project, descriptor, TextComponentAccessor.TEXT_FIELD_WHOLE_TEXT);
    }

    public void addBrowseFolderListener(Project project, FileChooserDescriptor descriptor,
                                        TextComponentAccessor<? super JTextField> accessor) {
        addBrowseFolderListener(project, descriptor, accessor, VirtualFile::getPath);
    }

    public void addBrowseFolderListener(Project project, FileChooserDescriptor descriptor,
                                        TextComponentAccessor<? super JTextField> accessor,
                                        Function<? super VirtualFile, String> chosenText) {
        if (disposed) return;
        if (chooserListener != null) browse.removeActionListener(chooserListener);
        browse.setEnabled(FileChooser.isAvailable());
        chooserListener = event -> {
            if (project != null && project.isDisposed()) return;
            String current = accessor.getText(text);
            var initial = current.isBlank() ? null : LocalFileSystem.getInstance().findFileByIoFile(new File(current));
            var selected = FileChooser.chooseFiles(descriptor, this, project, initial);
            if (selected.length > 0) accessor.setText(text, chosenText.apply(selected[0]));
        };
        browse.addActionListener(chooserListener);
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        for (var listener : browse.getActionListeners()) browse.removeActionListener(listener);
        for (var registration : documentListeners) registration.document().removeDocumentListener(registration.listener());
        documentListeners.clear();
        chooserListener = null;
        browse.setEnabled(false);
    }
}

package com.intellij.openapi.ui;

import com.intellij.openapi.Disposable;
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
import javax.swing.JFileChooser;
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
        browse.setEnabled(!GraphicsEnvironment.isHeadless());
        chooserListener = event -> {
            if (project != null && project.isDisposed()) return;
            var chooser = new JFileChooser();
            chooser.setDialogTitle(descriptor.getTitle());
            chooser.setMultiSelectionEnabled(descriptor.isChooseMultiple());
            chooser.setFileSelectionMode(descriptor.isChooseFolders()
                    ? (descriptor.isChooseFiles() ? JFileChooser.FILES_AND_DIRECTORIES : JFileChooser.DIRECTORIES_ONLY)
                    : JFileChooser.FILES_ONLY);
            String current = accessor.getText(text);
            if (!current.isBlank()) chooser.setSelectedFile(new File(current));
            chooser.setFileFilter(new javax.swing.filechooser.FileFilter() {
                @Override public boolean accept(File file) {
                    if (file.isDirectory()) return true;
                    var virtual = LocalFileSystem.getInstance().findFileByIoFile(file);
                    return virtual != null && descriptor.isFileSelectable(virtual);
                }
                @Override public String getDescription() { return "Supported files"; }
            });
            chooser.setAcceptAllFileFilterUsed(false);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                var selected = chooser.getSelectedFile();
                if (selected == null) return;
                var virtual = LocalFileSystem.getInstance().findFileByIoFile(selected);
                if (virtual != null && descriptor.isFileSelectable(virtual))
                    accessor.setText(text, chosenText.apply(virtual));
            }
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

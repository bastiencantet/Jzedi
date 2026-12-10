package com.intellij.openapi.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.components.JBTextField;
import java.awt.BorderLayout;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionListener;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentListener;

public class TextFieldWithBrowseButton extends JPanel {
    private final JTextField text;
    private final JButton browse = new JButton("Browse…");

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
        if (parent != null) Disposer.register(parent, () -> {
            for (var registered : browse.getActionListeners()) browse.removeActionListener(registered);
            browse.setEnabled(false);
        });
    }

    public JTextField getTextField() { return text; }
    public JTextField getChildComponent() { return text; }
    public String getText() { return text.getText(); }
    public void setText(String value) { text.setText(value); }
    public boolean isEditable() { return text.isEditable(); }
    public void setEditable(boolean editable) { text.setEditable(editable); }
    public void addDocumentListener(DocumentListener listener) { text.getDocument().addDocumentListener(listener); }

    public void addBrowseFolderListener(Project project, FileChooserDescriptor descriptor) {
        browse.setEnabled(!GraphicsEnvironment.isHeadless());
        browse.addActionListener(event -> {
            if (project != null && project.isDisposed()) return;
            var chooser = new JFileChooser();
            chooser.setDialogTitle(descriptor.getTitle());
            chooser.setMultiSelectionEnabled(descriptor.isChooseMultiple());
            chooser.setFileSelectionMode(descriptor.isChooseFolders()
                    ? (descriptor.isChooseFiles() ? JFileChooser.FILES_AND_DIRECTORIES : JFileChooser.DIRECTORIES_ONLY)
                    : JFileChooser.FILES_ONLY);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                setText(chooser.getSelectedFile().getPath());
        });
    }
}

package com.intellij.ui;

import com.intellij.ui.components.JBTextField;
import java.awt.BorderLayout;
import javax.swing.JPanel;

public class SearchTextField extends JPanel {
    private final JBTextField editor;

    public SearchTextField() { this(""); }

    public SearchTextField(String text) {
        super(new BorderLayout());
        editor = new JBTextField(text, 20);
        editor.getAccessibleContext().setAccessibleName("Search");
        add(editor, BorderLayout.CENTER);
    }

    public JBTextField getTextEditor() { return editor; }
}

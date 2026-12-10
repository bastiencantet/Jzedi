package com.intellij.ui;

import com.intellij.ui.components.JBTextField;
import java.awt.BorderLayout;
import javax.swing.JList;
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

    public void setText(String text) { editor.setText(text); }
    public String getText() { return editor.getText(); }

    public void hidePopup() {
        var popup = editor.getComponentPopupMenu();
        if (popup != null) popup.setVisible(false);
    }

    protected Runnable createItemChosenCallback(JList<?> list) {
        return () -> {
            Object value = list.getSelectedValue();
            if (value == null) return;
            setText(value.toString());
            hidePopup();
        };
    }

    public JBTextField getTextEditor() { return editor; }
}

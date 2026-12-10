package com.intellij.ui.components;

import javax.swing.JTextField;
import javax.swing.text.Document;

public class JBTextField extends JTextField {
    public JBTextField() {}
    public JBTextField(String text) { super(text); }
    public JBTextField(int columns) { super(columns); }
    public JBTextField(String text, int columns) { super(text, columns); }
    public JBTextField(Document document, String text, int columns) { super(document, text, columns); }
}

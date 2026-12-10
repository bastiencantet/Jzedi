package com.intellij.ui.components;

import javax.swing.JTextArea;
import javax.swing.text.Document;

public class JBTextArea extends JTextArea {
    public JBTextArea() {
        super();
    }

    public JBTextArea(String text) {
        super(text);
    }

    public JBTextArea(int rows, int columns) {
        super(rows, columns);
    }

    public JBTextArea(String text, int rows, int columns) {
        super(text, rows, columns);
    }

    public JBTextArea(Document document) {
        super(document);
    }

    public JBTextArea(Document document, String text, int rows, int columns) {
        super(document, text, rows, columns);
    }
}

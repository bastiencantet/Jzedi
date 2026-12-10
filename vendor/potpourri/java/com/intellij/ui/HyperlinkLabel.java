package com.intellij.ui;

import javax.swing.JButton;

public class HyperlinkLabel extends JButton {
    public HyperlinkLabel(String text) {
        super(text);
        setBorderPainted(false);
        setContentAreaFilled(false);
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
    }
}

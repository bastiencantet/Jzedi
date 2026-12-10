package com.intellij.ui.components;

import java.awt.Color;
import java.awt.LayoutManager;
import javax.swing.JPanel;
import javax.swing.border.Border;

public class JBPanel<T extends JBPanel<T>> extends JPanel {
    public JBPanel() {}
    public JBPanel(LayoutManager layout) { super(layout); }
    public JBPanel(boolean doubleBuffered) { super(doubleBuffered); }
    public JBPanel(LayoutManager layout, boolean doubleBuffered) { super(layout, doubleBuffered); }

    @SuppressWarnings("unchecked")
    public T withBorder(Border border) {
        setBorder(border);
        return (T) this;
    }

    @SuppressWarnings("unchecked")
    public T withBackground(Color background) {
        setBackground(background);
        return (T) this;
    }
}

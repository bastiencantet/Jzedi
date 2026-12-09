package com.intellij.ui.components;

import java.awt.LayoutManager;
import javax.swing.JPanel;

public class JBPanel<T extends JBPanel<T>> extends JPanel {
    public JBPanel() {}
    public JBPanel(LayoutManager layout) { super(layout); }
    public JBPanel(boolean doubleBuffered) { super(doubleBuffered); }
    public JBPanel(LayoutManager layout, boolean doubleBuffered) { super(layout, doubleBuffered); }
}

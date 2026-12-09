package com.intellij.ui.components;

import java.awt.Component;
import javax.swing.JScrollPane;

public class JBScrollPane extends JScrollPane {
    public JBScrollPane() { super(); }
    public JBScrollPane(Component view) { super(view); }
    public JBScrollPane(int vertical, int horizontal) { super(vertical, horizontal); }
    public JBScrollPane(Component view, int vertical, int horizontal) { super(view, vertical, horizontal); }
}

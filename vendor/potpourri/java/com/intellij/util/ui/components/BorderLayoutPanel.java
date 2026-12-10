package com.intellij.util.ui.components;

import java.awt.BorderLayout;
import java.awt.Component;
import javax.swing.JPanel;

public class BorderLayoutPanel extends JPanel {
    public BorderLayoutPanel() { super(new BorderLayout()); }

    public BorderLayoutPanel addToCenter(Component component) {
        add(component, BorderLayout.CENTER);
        return this;
    }

    public BorderLayoutPanel addToTop(Component component) {
        add(component, BorderLayout.NORTH);
        return this;
    }
}

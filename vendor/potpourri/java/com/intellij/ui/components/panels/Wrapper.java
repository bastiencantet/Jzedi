package com.intellij.ui.components.panels;

import java.awt.BorderLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;

public class Wrapper extends JPanel {
    public Wrapper() { super(new BorderLayout()); }

    public Wrapper(JComponent content) {
        this();
        setContent(content);
    }

    public void setContent(JComponent content) {
        removeAll();
        if (content != null) add(content, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    public JComponent getTargetComponent() {
        return getComponentCount() == 0 ? null : (JComponent) getComponent(0);
    }
}

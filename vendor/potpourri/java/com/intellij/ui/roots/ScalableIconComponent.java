package com.intellij.ui.roots;

import java.awt.Dimension;
import java.awt.Graphics;
import javax.swing.Icon;
import javax.swing.JComponent;

public class ScalableIconComponent extends JComponent {
    private final Icon normal;
    private final Icon compact;

    public ScalableIconComponent(Icon normal, Icon compact) {
        this.normal = java.util.Objects.requireNonNull(normal);
        this.compact = java.util.Objects.requireNonNull(compact);
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension(normal.getIconWidth(), normal.getIconHeight());
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Icon icon = getWidth() < normal.getIconWidth() || getHeight() < normal.getIconHeight()
            ? compact : normal;
        icon.paintIcon(this, graphics, (getWidth() - icon.getIconWidth()) / 2,
            (getHeight() - icon.getIconHeight()) / 2);
    }
}

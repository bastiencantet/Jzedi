package com.intellij.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Objects;
import javax.swing.Icon;
import javax.swing.SwingConstants;

public final class BadgeIconSupplier {
    private final Icon base;

    public BadgeIconSupplier(Icon base) { this.base = Objects.requireNonNull(base); }

    public Icon getLiveIndicatorIcon() {
        return withBadge(JBColor.namedColor("Icon.Badge.Live", new Color(0x2F9E52)));
    }

    public Icon getWarningIcon() {
        return withBadge(JBColor.namedColor("Icon.Badge.Warning", new Color(0xCB7600)));
    }

    private Icon withBadge(Color color) {
        int diameter = Math.min(base.getIconWidth(), base.getIconHeight()) / 2;
        if (diameter < 2) return base;
        var layered = new LayeredIcon(2);
        layered.setIcon(base, 0);
        layered.setIcon(new Icon() {
            @Override public int getIconWidth() { return diameter; }
            @Override public int getIconHeight() { return diameter; }
            @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
                var copy = graphics.create();
                try {
                    if (copy instanceof Graphics2D g2) {
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    }
                    copy.setColor(color);
                    copy.fillOval(x, y, diameter, diameter);
                } finally {
                    copy.dispose();
                }
            }
        }, 1, SwingConstants.SOUTH_EAST);
        return layered;
    }
}

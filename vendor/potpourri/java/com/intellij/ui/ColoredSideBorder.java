package com.intellij.ui;

import java.awt.*;
import javax.swing.border.AbstractBorder;

public class ColoredSideBorder extends AbstractBorder {
    private final Color top, left, bottom, right;
    private final int width;

    public ColoredSideBorder(Color top, Color left, Color bottom, Color right, int thickness) {
        if (thickness < 0) throw new IllegalArgumentException("Negative border thickness");
        this.top = top;
        this.left = left;
        this.bottom = bottom;
        this.right = right;
        width = thickness;
    }
    @Override public Insets getBorderInsets(Component component, Insets insets) {
        insets.set(top == null ? 0 : width, left == null ? 0 : width,
                   bottom == null ? 0 : width, right == null ? 0 : width);
        return insets;
    }
    @Override public void paintBorder(Component component, Graphics graphics, int x, int y, int w, int h) {
        Graphics g = graphics.create(x, y, w, h);
        try {
            if (top != null) { g.setColor(top); g.fillRect(0, 0, w, width); }
            if (bottom != null) { g.setColor(bottom); g.fillRect(0, h - width, w, width); }
            if (left != null) { g.setColor(left); g.fillRect(0, 0, width, h); }
            if (right != null) { g.setColor(right); g.fillRect(w - width, 0, width, h); }
        } finally { g.dispose(); }
    }
}

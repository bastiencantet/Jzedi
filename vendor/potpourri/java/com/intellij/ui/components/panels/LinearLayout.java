package com.intellij.ui.components.panels;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.LayoutManager;
import javax.swing.SwingConstants;

class LinearLayout implements LayoutManager {
    private final boolean horizontal;
    private final int gap;
    private final int alignment;

    LinearLayout(boolean horizontal, int gap, int alignment) {
        this.horizontal = horizontal;
        this.gap = gap;
        this.alignment = alignment;
    }

    @Override public void addLayoutComponent(String name, Component child) {}
    @Override public void removeLayoutComponent(Component child) {}

    private Dimension measure(Container parent, boolean minimum) {
        synchronized (parent.getTreeLock()) {
            int length = 0, cross = 0, count = 0;
            for (var child : parent.getComponents()) {
                if (!child.isVisible()) continue;
                var size = minimum ? child.getMinimumSize() : child.getPreferredSize();
                length += horizontal ? size.width : size.height;
                cross = Math.max(cross, horizontal ? size.height : size.width);
                if (count++ > 0) length += gap;
            }
            var insets = parent.getInsets();
            return new Dimension((horizontal ? length : cross) + insets.left + insets.right,
                    (horizontal ? cross : length) + insets.top + insets.bottom);
        }
    }

    @Override public Dimension preferredLayoutSize(Container parent) { return measure(parent, false); }
    @Override public Dimension minimumLayoutSize(Container parent) { return measure(parent, true); }

    @Override public void layoutContainer(Container parent) {
        synchronized (parent.getTreeLock()) {
            var insets = parent.getInsets();
            int position = horizontal ? insets.left : insets.top;
            int available = horizontal ? parent.getHeight() - insets.top - insets.bottom
                    : parent.getWidth() - insets.left - insets.right;
            for (var child : parent.getComponents()) {
                if (!child.isVisible()) continue;
                var size = child.getPreferredSize();
                int remaining = Math.max(0, available - (horizontal ? size.height : size.width));
                int offset = switch (alignment) {
                    case SwingConstants.CENTER -> remaining / 2;
                    case SwingConstants.RIGHT, SwingConstants.BOTTOM, SwingConstants.TRAILING -> remaining;
                    default -> 0;
                };
                if (horizontal) child.setBounds(position, insets.top + offset, size.width, size.height);
                else child.setBounds(insets.left + offset, position, size.width, size.height);
                position += (horizontal ? size.width : size.height) + gap;
            }
        }
    }
}

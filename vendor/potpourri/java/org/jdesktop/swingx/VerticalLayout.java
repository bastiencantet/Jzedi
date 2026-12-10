package org.jdesktop.swingx;

import java.awt.*;

/** Stack visible children at their preferred heights across the available width. */
public class VerticalLayout implements LayoutManager {
    private final int gap;
    public VerticalLayout() { this(0); }
    public VerticalLayout(int gap) { this.gap = gap; }
    public int getGap() { return gap; }
    public void addLayoutComponent(String name, Component child) {}
    public void removeLayoutComponent(Component child) {}
    public Dimension preferredLayoutSize(Container parent) { return measure(parent, false); }
    public Dimension minimumLayoutSize(Container parent) { return measure(parent, true); }

    private Dimension measure(Container parent, boolean minimum) {
        synchronized (parent.getTreeLock()) {
            Insets insets = parent.getInsets();
            int width = 0, height = 0, count = 0;
            for (Component child : parent.getComponents()) {
                if (!child.isVisible()) continue;
                Dimension size = minimum ? child.getMinimumSize() : child.getPreferredSize();
                width = Math.max(width, size.width);
                height += size.height;
                if (count++ > 0) height += gap;
            }
            return new Dimension(width + insets.left + insets.right, height + insets.top + insets.bottom);
        }
    }

    public void layoutContainer(Container parent) {
        synchronized (parent.getTreeLock()) {
            Insets insets = parent.getInsets();
            int y = insets.top;
            int width = Math.max(0, parent.getWidth() - insets.left - insets.right);
            for (Component child : parent.getComponents()) {
                if (!child.isVisible()) continue;
                int height = child.getPreferredSize().height;
                child.setBounds(insets.left, y, width, height);
                y += height + gap;
            }
        }
    }
}

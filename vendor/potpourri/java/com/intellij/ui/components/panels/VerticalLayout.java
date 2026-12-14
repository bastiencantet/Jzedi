package com.intellij.ui.components.panels;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager2;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingConstants;

public final class VerticalLayout implements LayoutManager2 {
    public static final int FILL = -1;
    public static final String TOP = "TOP";
    public static final String CENTER = "CENTER";
    public static final String BOTTOM = "BOTTOM";

    private final List<Component> top = new ArrayList<>();
    private final List<Component> center = new ArrayList<>();
    private final List<Component> bottom = new ArrayList<>();
    private final int gap;
    private final int alignment;

    public VerticalLayout(int gap) { this(gap, FILL); }

    public VerticalLayout(int gap, int alignment) {
        if (alignment != FILL && alignment != SwingConstants.LEFT
                && alignment != SwingConstants.CENTER && alignment != SwingConstants.RIGHT) {
            throw new IllegalArgumentException("Invalid vertical layout alignment: " + alignment);
        }
        this.gap = Math.max(0, gap);
        this.alignment = alignment;
    }

    @Override public void addLayoutComponent(Component child, Object constraints) {
        if (constraints != null && !(constraints instanceof String))
            throw new IllegalArgumentException("Expected a vertical layout position");
        addLayoutComponent((String) constraints, child);
    }

    @Override public void addLayoutComponent(String position, Component child) {
        List<Component> group;
        if (position == null || TOP.equalsIgnoreCase(position)) group = top;
        else if (CENTER.equalsIgnoreCase(position)) group = center;
        else if (BOTTOM.equalsIgnoreCase(position)) group = bottom;
        else throw new IllegalArgumentException("Invalid vertical layout position: " + position);
        synchronized (child.getTreeLock()) {
            removeLayoutComponent(child);
            group.add(child);
        }
    }

    @Override public void removeLayoutComponent(Component child) {
        synchronized (child.getTreeLock()) {
            top.remove(child);
            center.remove(child);
            bottom.remove(child);
        }
    }

    public List<? extends Component> getComponents() {
        var order = new ArrayList<Component>(top);
        order.addAll(center);
        order.addAll(bottom);
        return List.copyOf(order);
    }

    @Override public Dimension maximumLayoutSize(Container parent) {
        return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    @Override public float getLayoutAlignmentX(Container parent) { return 0.5f; }
    @Override public float getLayoutAlignmentY(Container parent) { return 0.5f; }
    @Override public void invalidateLayout(Container parent) {}

    @Override public Dimension preferredLayoutSize(Container parent) { return measure(parent, true); }
    @Override public Dimension minimumLayoutSize(Container parent) { return measure(parent, false); }

    private Dimension measure(Container parent, boolean balanceCenter) {
        synchronized (parent.getTreeLock()) {
            Dimension above = groupSize(top);
            Dimension middle = groupSize(center);
            Dimension below = groupSize(bottom);
            int width = 0, height = 0, groups = 0;
            for (Dimension size : new Dimension[]{above, middle, below}) {
                if (size == null) continue;
                width = Math.max(width, size.width);
                height += size.height;
                if (groups++ > 0) height += 2 * gap;
            }
            if (balanceCenter && middle != null) height += Math.abs(height(above) - height(below));
            Insets insets = parent.getInsets();
            return new Dimension(width + insets.left + insets.right, height + insets.top + insets.bottom);
        }
    }

    private Dimension groupSize(List<Component> group) {
        Dimension size = null;
        for (Component child : group) {
            if (!child.isVisible()) continue;
            Dimension preferred = child.getPreferredSize();
            if (size == null) size = new Dimension(preferred);
            else {
                size.height += gap + preferred.height;
                size.width = Math.max(size.width, preferred.width);
            }
        }
        return size;
    }

    private static int height(Dimension size) { return size == null ? 0 : size.height; }

    @Override public void layoutContainer(Container parent) {
        synchronized (parent.getTreeLock()) {
            Insets insets = parent.getInsets();
            int width = Math.max(0, parent.getWidth() - insets.left - insets.right);
            int height = Math.max(0, parent.getHeight() - insets.top - insets.bottom);
            Dimension above = groupSize(top);
            Dimension middle = groupSize(center);
            Dimension below = groupSize(bottom);
            int afterTop = above == null ? 0 : place(top, 0, width, insets) + gap;
            int bottomY = Math.max(afterTop, height - height(below));
            if (middle != null) {
                int centerY = Math.max(afterTop,
                        Math.min((height - middle.height) / 2, bottomY - middle.height - 2 * gap));
                bottomY = Math.max(bottomY, place(center, centerY, width, insets) + gap);
            }
            if (below != null) place(bottom, bottomY, width, insets);
        }
    }

    private int place(List<Component> group, int y, int width, Insets insets) {
        for (Component child : group) {
            if (!child.isVisible()) continue;
            Dimension preferred = child.getPreferredSize();
            int x = switch (alignment) {
                case SwingConstants.CENTER -> (width - preferred.width) / 2;
                case SwingConstants.RIGHT -> width - preferred.width;
                default -> 0;
            };
            child.setBounds(insets.left + x, insets.top + y, alignment == FILL ? width : preferred.width, preferred.height);
            y += preferred.height + gap;
        }
        return y;
    }
}

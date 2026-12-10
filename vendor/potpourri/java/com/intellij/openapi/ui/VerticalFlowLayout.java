package com.intellij.openapi.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;

public class VerticalFlowLayout extends FlowLayout {
    public static final int TOP = 0;
    public static final int MIDDLE = 1;
    public static final int BOTTOM = 2;

    private boolean horizontalFill;
    private boolean verticalFill;

    public VerticalFlowLayout() { this(TOP); }

    public VerticalFlowLayout(int alignment) { this(alignment, true, false); }

    public VerticalFlowLayout(boolean horizontalFill, boolean verticalFill) {
        this(TOP, horizontalFill, verticalFill);
    }

    public VerticalFlowLayout(int alignment, boolean horizontalFill, boolean verticalFill) {
        this(alignment, 5, 5, horizontalFill, verticalFill);
    }

    public VerticalFlowLayout(int hgap, int vgap) { this(TOP, hgap, vgap, true, false); }

    public VerticalFlowLayout(int alignment, int hgap, int vgap, boolean horizontalFill, boolean verticalFill) {
        super(alignment, hgap, vgap);
        this.horizontalFill = horizontalFill;
        this.verticalFill = verticalFill;
    }

    public boolean getHorizontalFill() { return horizontalFill; }
    public void setHorizontalFill(boolean fill) { horizontalFill = fill; }
    public boolean getVerticalFill() { return verticalFill; }
    public void setVerticalFill(boolean fill) { verticalFill = fill; }

    @Override public Dimension preferredLayoutSize(Container parent) { return measure(parent, false); }
    @Override public Dimension minimumLayoutSize(Container parent) { return measure(parent, true); }

    private Dimension measure(Container parent, boolean minimum) {
        synchronized (parent.getTreeLock()) {
            var insets = parent.getInsets();
            int width = 0;
            int height = 0;
            int count = 0;
            for (var child : parent.getComponents()) {
                if (!child.isVisible()) continue;
                var size = minimum ? child.getMinimumSize() : child.getPreferredSize();
                width = Math.max(width, size.width);
                height += size.height;
                count++;
            }
            return new Dimension(width + insets.left + insets.right + 2 * getHgap(),
                    height + insets.top + insets.bottom + (2 + Math.max(0, count - 1)) * getVgap());
        }
    }

    @Override public void layoutContainer(Container parent) {
        synchronized (parent.getTreeLock()) {
            var insets = parent.getInsets();
            int x = insets.left + getHgap();
            int y = insets.top + getVgap();
            int height = Math.max(0, parent.getHeight() - insets.bottom - getVgap() - y);
            int width = Math.max(0, parent.getWidth() - insets.right - getHgap() - x);
            List<Component> column = new ArrayList<>();
            int columnHeight = 0;
            int columnWidth = 0;
            for (var child : parent.getComponents()) {
                if (!child.isVisible()) continue;
                var size = child.getPreferredSize();
                int gap = column.isEmpty() ? 0 : getVgap();
                if (!column.isEmpty() && columnHeight + gap + size.height > height) {
                    placeColumn(column, x, y, columnWidth, height - columnHeight, false);
                    x += columnWidth + getHgap();
                    column.clear();
                    columnHeight = 0;
                    columnWidth = 0;
                    gap = 0;
                }
                child.setSize(horizontalFill ? width : size.width, size.height);
                columnHeight += gap + size.height;
                columnWidth = Math.max(columnWidth, child.getWidth());
                column.add(child);
            }
            placeColumn(column, x, y, columnWidth, height - columnHeight, verticalFill);
        }
    }

    private void placeColumn(List<Component> column, int x, int y, int width, int remaining, boolean fill) {
        int spare = Math.max(0, remaining);
        if (!fill) {
            if (getAlignment() == MIDDLE) y += spare / 2;
            if (getAlignment() == BOTTOM) y += spare;
        }
        for (int i = 0; i < column.size(); i++) {
            var child = column.get(i);
            int height = child.getHeight() + (fill && i == column.size() - 1 ? spare : 0);
            child.setBounds(x + (width - child.getWidth()) / 2, y, child.getWidth(), height);
            y += height + getVgap();
        }
    }
}

package com.intellij.uiDesigner.core;

import java.awt.Dimension;

public final class GridConstraints {
    public static final int FILL_NONE = 0, FILL_HORIZONTAL = 1, FILL_VERTICAL = 2, FILL_BOTH = 3;
    public static final int ANCHOR_CENTER = 0, ANCHOR_NORTH = 1, ANCHOR_SOUTH = 2,
        ANCHOR_EAST = 4, ANCHOR_WEST = 8, ANCHOR_NORTHEAST = 5, ANCHOR_NORTHWEST = 9,
        ANCHOR_SOUTHEAST = 6, ANCHOR_SOUTHWEST = 10;
    public static final int SIZEPOLICY_FIXED = 0, SIZEPOLICY_CAN_SHRINK = 1,
        SIZEPOLICY_CAN_GROW = 2, SIZEPOLICY_WANT_GROW = 4;

    private final int row, column, rowSpan, colSpan, anchor, horizontal, vertical, indent;
    private int fill;
    private final boolean parentLayout;
    public final Dimension myMinimumSize, myPreferredSize, myMaximumSize;

    public GridConstraints() { this(0, 0, 1, 1, 0, 0, 3, 3, null, null, null); }
    public GridConstraints(int row, int column, int rows, int columns, int anchor, int fill,
                           int horizontal, int vertical, Dimension min, Dimension pref, Dimension max) {
        this(row, column, rows, columns, anchor, fill, horizontal, vertical, min, pref, max, 0, false);
    }
    public GridConstraints(int row, int column, int rows, int columns, int anchor, int fill,
                           int horizontal, int vertical, Dimension min, Dimension pref, Dimension max, int indent) {
        this(row, column, rows, columns, anchor, fill, horizontal, vertical, min, pref, max, indent, false);
    }
    public GridConstraints(int row, int column, int rows, int columns, int anchor, int fill,
                           int horizontal, int vertical, Dimension min, Dimension pref, Dimension max,
                           int indent, boolean parentLayout) {
        if (row < 0 || column < 0 || rows < 1 || columns < 1 || indent < 0)
            throw new IllegalArgumentException("Invalid grid cell");
        this.row = row;
        this.column = column;
        rowSpan = rows;
        colSpan = columns;
        this.anchor = anchor;
        this.fill = fill;
        this.horizontal = horizontal;
        this.vertical = vertical;
        this.indent = indent;
        this.parentLayout = parentLayout;
        myMinimumSize = copy(min);
        myPreferredSize = copy(pref);
        myMaximumSize = copy(max);
    }

    private static Dimension copy(Dimension value) {
        return value == null ? new Dimension(-1, -1) : new Dimension(value);
    }
    public int getRow() { return row; }
    public int getColumn() { return column; }
    public int getRowSpan() { return rowSpan; }
    public int getColSpan() { return colSpan; }
    public int getAnchor() { return anchor; }
    public int getFill() { return fill; }
    public void setFill(int fill) {
        if (fill < FILL_NONE || fill > FILL_BOTH) throw new IllegalArgumentException("Invalid grid fill");
        this.fill = fill;
    }
    public int getHSizePolicy() { return horizontal; }
    public int getVSizePolicy() { return vertical; }
    public int getIndent() { return indent; }
    public boolean isUseParentLayout() { return parentLayout; }
}

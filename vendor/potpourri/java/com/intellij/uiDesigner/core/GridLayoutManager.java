package com.intellij.uiDesigner.core;

import java.awt.*;

/** Maps the form designer's cell coordinates to Swing's layout engine. */
public final class GridLayoutManager extends GridBagLayout {
    private final int rows, columns, horizontalGap, verticalGap;
    private final Insets margin;

    public GridLayoutManager(int rows, int columns) { this(rows, columns, new Insets(0, 0, 0, 0), -1, -1); }
    public GridLayoutManager(int rows, int columns, Insets margin, int hGap, int vGap) {
        this(rows, columns, margin, hGap, vGap, false, false);
    }
    public GridLayoutManager(int rows, int columns, Insets margin, int hGap, int vGap,
                             boolean equalColumns, boolean equalRows) {
        if (rows < 1 || columns < 1 || rows > 4096 || columns > 4096)
            throw new IllegalArgumentException("Invalid grid dimensions");
        this.rows = rows;
        this.columns = columns;
        this.margin = (Insets)margin.clone();
        horizontalGap = hGap < 0 ? 10 : hGap;
        verticalGap = vGap < 0 ? 5 : vGap;
        if (equalColumns) java.util.Arrays.fill(columnWeights = new double[columns], 1);
        if (equalRows) java.util.Arrays.fill(rowWeights = new double[rows], 1);
    }
    public int getRowCount() { return rows; }
    public int getColumnCount() { return columns; }

    private static Dimension resolve(Dimension requested, Dimension defaults) {
        return new Dimension(requested.width < 0 ? defaults.width : requested.width,
                             requested.height < 0 ? defaults.height : requested.height);
    }

    @Override public void addLayoutComponent(Component component, Object constraints) {
        if (!(constraints instanceof GridConstraints cell)) {
            super.addLayoutComponent(component, constraints);
            return;
        }
        var c = new GridBagConstraints();
        c.gridx = cell.getColumn();
        c.gridy = cell.getRow();
        c.gridwidth = cell.getColSpan();
        c.gridheight = cell.getRowSpan();
        if (c.gridx > columns - c.gridwidth || c.gridy > rows - c.gridheight)
            throw new IllegalArgumentException("Cell outside form grid");
        c.fill = switch (cell.getFill()) {
            case GridConstraints.FILL_HORIZONTAL -> GridBagConstraints.HORIZONTAL;
            case GridConstraints.FILL_VERTICAL -> GridBagConstraints.VERTICAL;
            case GridConstraints.FILL_BOTH -> GridBagConstraints.BOTH;
            default -> GridBagConstraints.NONE;
        };
        c.anchor = switch (cell.getAnchor()) {
            case GridConstraints.ANCHOR_NORTH -> GridBagConstraints.NORTH;
            case GridConstraints.ANCHOR_SOUTH -> GridBagConstraints.SOUTH;
            case GridConstraints.ANCHOR_WEST -> GridBagConstraints.WEST;
            case GridConstraints.ANCHOR_EAST -> GridBagConstraints.EAST;
            case GridConstraints.ANCHOR_NORTHEAST -> GridBagConstraints.NORTHEAST;
            case GridConstraints.ANCHOR_NORTHWEST -> GridBagConstraints.NORTHWEST;
            case GridConstraints.ANCHOR_SOUTHEAST -> GridBagConstraints.SOUTHEAST;
            case GridConstraints.ANCHOR_SOUTHWEST -> GridBagConstraints.SOUTHWEST;
            default -> GridBagConstraints.CENTER;
        };
        c.weightx = (cell.getHSizePolicy() & 6) == 0 ? 0 : 1;
        c.weighty = (cell.getVSizePolicy() & 6) == 0 ? 0 : 1;
        c.insets = new Insets(c.gridy == 0 ? margin.top : verticalGap,
            (c.gridx == 0 ? margin.left : horizontalGap) + 10 * cell.getIndent(),
            c.gridy + c.gridheight == rows ? margin.bottom : 0,
            c.gridx + c.gridwidth == columns ? margin.right : 0);
        if (cell.myMinimumSize.width >= 0 || cell.myMinimumSize.height >= 0)
            component.setMinimumSize(resolve(cell.myMinimumSize, component.getMinimumSize()));
        if (cell.myPreferredSize.width >= 0 || cell.myPreferredSize.height >= 0)
            component.setPreferredSize(resolve(cell.myPreferredSize, component.getPreferredSize()));
        if (cell.myMaximumSize.width >= 0 || cell.myMaximumSize.height >= 0)
            component.setMaximumSize(resolve(cell.myMaximumSize, component.getMaximumSize()));
        super.addLayoutComponent(component, c);
    }
}

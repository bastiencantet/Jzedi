package com.intellij.ui;

public final class TableCell {
    public final int row;
    public final int column;

    public TableCell(int row, int column) {
        this.row = row;
        this.column = column;
    }

    public boolean at(int row, int column) { return this.row == row && this.column == column; }

    @Override public boolean equals(Object other) {
        return other instanceof TableCell cell && cell.at(row, column);
    }

    @Override public int hashCode() { return 29 * row + column; }
}

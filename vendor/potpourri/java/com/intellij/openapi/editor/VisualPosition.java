package com.intellij.openapi.editor;

public final class VisualPosition implements Comparable<VisualPosition> {
    public final int line, column;
    public final boolean leansRight;

    public VisualPosition(int line, int column) { this(line, column, false); }
    public VisualPosition(int line, int column, boolean leansRight) {
        if (line < 0 || column < 0) throw new IllegalArgumentException("Invalid visual position");
        this.line = line;
        this.column = column;
        this.leansRight = leansRight;
    }
    @Override public int compareTo(VisualPosition other) {
        int order = Integer.compare(line, other.line);
        return order == 0 ? Integer.compare(column, other.column) : order;
    }
    @Override public boolean equals(Object other) {
        return other instanceof VisualPosition p && p.line == line && p.column == column;
    }
    @Override public int hashCode() { return 31 * line + column; }
}

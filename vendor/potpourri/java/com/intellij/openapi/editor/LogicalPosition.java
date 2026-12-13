package com.intellij.openapi.editor;

public class LogicalPosition implements Comparable<LogicalPosition> {
    public final int line, column;
    public final boolean leansForward;

    public LogicalPosition(int line, int column) {
        this(line, column, false);
    }

    public LogicalPosition(int line, int column, boolean leansForward) {
        if (line < 0 || column < 0) throw new IllegalArgumentException("Invalid logical position");
        this.line = line;
        this.column = column;
        this.leansForward = leansForward;
    }
    public int compareTo(LogicalPosition other) {
        int result = Integer.compare(line, other.line);
        return result == 0 ? Integer.compare(column, other.column) : result;
    }
    @Override public boolean equals(Object other) {
        return other instanceof LogicalPosition p && line == p.line && column == p.column;
    }
    @Override public int hashCode() { return 31 * line + column; }
}

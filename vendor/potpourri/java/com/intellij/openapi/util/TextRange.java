package com.intellij.openapi.util;

public final class TextRange {
    private final int start, end;

    public TextRange(int start, int end) {
        if (start < 0 || end < start) throw new IllegalArgumentException("Invalid range");
        this.start = start;
        this.end = end;
    }

    public int getStartOffset() { return start; }
    public int getEndOffset() { return end; }
    public int getLength() { return end - start; }
    public boolean containsOffset(int offset) { return start <= offset && offset < end; }
    public String substring(String text) { return text.substring(start, end); }
    @Override public String toString() { return "(" + start + "," + end + ")"; }
}

package com.intellij.openapi.util;

public final class TextRange {
    private final int start, end;

    public TextRange(int start, int end) {
        if (start < 0 || end < start) throw new IllegalArgumentException("Invalid range");
        this.start = start;
        this.end = end;
    }

    public static TextRange create(int start, int end) { return new TextRange(start, end); }
    public static TextRange from(int start, int length) { return new TextRange(start, Math.addExact(start, length)); }
    public boolean isEmpty() { return start == end; }
    public boolean contains(int offset) { return start <= offset && offset <= end; }
    public boolean contains(TextRange range) { return start <= range.start && range.end <= end; }
    public int getStartOffset() { return start; }
    public int getEndOffset() { return end; }
    public int getLength() { return end - start; }
    public boolean containsOffset(int offset) { return start <= offset && offset < end; }
    public String substring(String text) { return text.substring(start, end); }
    @Override public String toString() { return "(" + start + "," + end + ")"; }
}

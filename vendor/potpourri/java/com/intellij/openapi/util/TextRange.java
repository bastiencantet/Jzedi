package com.intellij.openapi.util;

public class TextRange implements Segment {
    public static final TextRange EMPTY_RANGE = new TextRange(0, 0);
    public static final TextRange[] EMPTY_ARRAY = new TextRange[0];

    private final int start, end;

    public TextRange(int start, int end) {
        this(start, end, true);
    }

    protected TextRange(int start, int end, boolean checkRange) {
        if (checkRange && !isProperRange(start, end)) throw new IllegalArgumentException("Invalid range");
        this.start = start;
        this.end = end;
    }

    public static TextRange create(int start, int end) { return new TextRange(start, end); }
    public static TextRange from(int start, int length) { return new TextRange(start, Math.addExact(start, length)); }
    public boolean isEmpty() { return start >= end; }
    @Override public boolean contains(int offset) { return start <= offset && offset <= end; }
    public boolean contains(TextRange range) { return start <= range.start && range.end <= end; }
    @Override public int getStartOffset() { return start; }
    @Override public int getEndOffset() { return end; }
    public int getLength() { return end - start; }
    public boolean containsOffset(int offset) { return start <= offset && offset < end; }
    public String substring(String text) { return text.substring(start, end); }
    public static TextRange create(Segment range) {
        return create(range.getStartOffset(), range.getEndOffset());
    }

    public static TextRange allOf(String text) {
        return create(0, text.length());
    }

    public static boolean areSegmentsEqual(Segment first, Segment second) {
        return first.getStartOffset() == second.getStartOffset() && first.getEndOffset() == second.getEndOffset();
    }

    public static boolean isProperRange(int start, int end) {
        return start >= 0 && start <= end;
    }

    public static void assertProperRange(Segment range) {
        assertProperRange(range, "");
    }

    public static void assertProperRange(Segment range, Object message) {
        assertProperRange(range.getStartOffset(), range.getEndOffset(), message);
    }

    public static void assertProperRange(int start, int end, Object message) {
        if (!isProperRange(start, end))
            throw new IllegalArgumentException("Invalid range (" + start + "," + end + "): " + message);
    }

    public boolean contains(Segment range) {
        return containsRange(range.getStartOffset(), range.getEndOffset());
    }

    public boolean containsRange(int rangeStart, int rangeEnd) {
        return start <= rangeStart && rangeEnd <= end;
    }

    public boolean equalsToRange(int rangeStart, int rangeEnd) {
        return start == rangeStart && end == rangeEnd;
    }

    public TextRange shiftRight(int delta) {
        return delta == 0 ? this : create(Math.addExact(start, delta), Math.addExact(end, delta));
    }

    public TextRange shiftLeft(int delta) {
        return delta == 0 ? this : create(Math.subtractExact(start, delta), Math.subtractExact(end, delta));
    }

    public TextRange grown(int delta) {
        return delta == 0 ? this : create(start, Math.addExact(end, delta));
    }

    public boolean intersects(int rangeStart, int rangeEnd) {
        return Math.max(start, rangeStart) <= Math.min(end, rangeEnd);
    }

    public boolean intersects(Segment range) {
        return intersects(range.getStartOffset(), range.getEndOffset());
    }

    public boolean intersects(TextRange range) {
        return intersects(range.getStartOffset(), range.getEndOffset());
    }

    public boolean intersectsStrict(int rangeStart, int rangeEnd) {
        return Math.max(start, rangeStart) < Math.min(end, rangeEnd);
    }

    public boolean intersectsStrict(TextRange range) {
        return intersectsStrict(range.getStartOffset(), range.getEndOffset());
    }

    public TextRange intersection(TextRange range) {
        if (equalsToRange(range.start, range.end)) return this;
        int rangeStart = Math.max(start, range.start);
        int rangeEnd = Math.min(end, range.end);
        return isProperRange(rangeStart, rangeEnd) ? create(rangeStart, rangeEnd) : null;
    }

    public TextRange union(TextRange range) {
        if (equalsToRange(range.start, range.end)) return this;
        return create(Math.min(start, range.start), Math.max(end, range.end));
    }

    public TextRange cutOut(TextRange relativeRange) {
        assertProperRange(relativeRange);
        if (relativeRange.end > getLength()) throw new IllegalArgumentException("Subrange is outside this range");
        return create(start + relativeRange.start, start + relativeRange.end);
    }

    public CharSequence subSequence(CharSequence text) {
        return text.subSequence(start, end);
    }

    public String replace(String text, String replacement) {
        return text.substring(0, start) + replacement + text.substring(end);
    }

    @Override public boolean equals(Object other) {
        return other instanceof TextRange range && start == range.start && end == range.end;
    }

    @Override public int hashCode() { return start + end; }
    @Override public String toString() { return "(" + start + "," + end + ")"; }
}

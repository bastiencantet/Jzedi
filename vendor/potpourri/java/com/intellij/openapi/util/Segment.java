package com.intellij.openapi.util;

import java.util.Comparator;

public interface Segment {
    Segment[] EMPTY_ARRAY = new Segment[0];
    Comparator<Segment> BY_START_OFFSET_THEN_END_OFFSET = Comparator.comparingInt(Segment::getStartOffset)
            .thenComparingInt(Segment::getEndOffset);

    int getStartOffset();
    int getEndOffset();

    default boolean contains(int offset) {
        return getStartOffset() <= offset && offset < getEndOffset();
    }

    default boolean containsInclusive(int offset) {
        return getStartOffset() <= offset && offset <= getEndOffset();
    }
}

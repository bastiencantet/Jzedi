package com.intellij.openapi.editor;

import com.intellij.openapi.util.Segment;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolder;
import java.util.Comparator;

public interface RangeMarker extends UserDataHolder, Segment {
    Comparator<? super RangeMarker> BY_START_OFFSET = Comparator.comparingInt(RangeMarker::getStartOffset);

    Document getDocument();
    @Override int getStartOffset();
    @Override int getEndOffset();
    boolean isValid();
    void setGreedyToLeft(boolean value);
    void setGreedyToRight(boolean value);
    boolean isGreedyToLeft();
    boolean isGreedyToRight();
    void dispose();

    default TextRange getTextRange() { return new TextRange(getStartOffset(), getEndOffset()); }
}

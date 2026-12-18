package com.intellij.openapi.editor;

public interface FoldRegion extends RangeMarker {
    FoldRegion[] EMPTY_ARRAY = new FoldRegion[0];
    boolean isExpanded();
    void setExpanded(boolean value);
    String getPlaceholderText();
    Editor getEditor();
    FoldingGroup getGroup();
    boolean shouldNeverExpand();
    void setInnerHighlightersMuted(boolean value);
    boolean areInnerHighlightersMuted();
    void setGutterMarkEnabledForSingleLine(boolean value);
    boolean isGutterMarkEnabledForSingleLine();
    void setPlaceholderText(String text);
}

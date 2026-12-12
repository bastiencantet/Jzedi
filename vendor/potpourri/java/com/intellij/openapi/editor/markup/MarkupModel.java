package com.intellij.openapi.editor.markup;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.UserDataHolder;

public interface MarkupModel extends UserDataHolder {
    Document getDocument();
    RangeHighlighter addRangeHighlighter(int start, int end, int layer, TextAttributes attributes,
                                           HighlighterTargetArea target);
    RangeHighlighter[] getAllHighlighters();
    void removeHighlighter(RangeHighlighter highlighter);
    void removeAllHighlighters();
}

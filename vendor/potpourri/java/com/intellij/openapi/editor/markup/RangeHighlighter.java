package com.intellij.openapi.editor.markup;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.UserDataHolder;

public interface RangeHighlighter extends Disposable, UserDataHolder {
    int getStartOffset();
    int getEndOffset();
    boolean isValid();
    int getLayer();
    TextAttributes getTextAttributes();
    HighlighterTargetArea getTargetArea();
}

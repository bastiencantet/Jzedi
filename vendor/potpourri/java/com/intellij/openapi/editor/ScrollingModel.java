package com.intellij.openapi.editor;

public interface ScrollingModel {
    void scrollToCaret(ScrollType type);
    default void scrollTo(LogicalPosition position, ScrollType type) {
        throw new UnsupportedOperationException("The editor has no viewport");
    }
}

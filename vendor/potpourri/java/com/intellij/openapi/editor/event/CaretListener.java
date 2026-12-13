package com.intellij.openapi.editor.event;

public interface CaretListener extends java.util.EventListener {
    default void caretPositionChanged(CaretEvent event) {}
    default void caretAdded(CaretEvent event) {}
    default void caretRemoved(CaretEvent event) {}
}

package com.intellij.openapi.editor.event;

public interface EditorMouseMotionListener extends java.util.EventListener {
    default void mouseMoved(EditorMouseEvent event) {}
    default void mouseDragged(EditorMouseEvent event) {}
}

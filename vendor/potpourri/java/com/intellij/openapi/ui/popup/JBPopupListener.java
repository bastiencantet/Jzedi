package com.intellij.openapi.ui.popup;

public interface JBPopupListener {
    default void beforeShown(LightweightWindowEvent event) {}
    default void onClosed(LightweightWindowEvent event) {}
}

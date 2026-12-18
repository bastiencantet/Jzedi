package com.intellij.openapi.actionSystem;

public interface ShortcutSet {
    Shortcut[] getShortcuts();
    default boolean hasShortcuts() { return getShortcuts().length != 0; }
}

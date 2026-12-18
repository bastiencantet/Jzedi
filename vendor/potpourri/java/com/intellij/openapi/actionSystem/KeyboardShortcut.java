package com.intellij.openapi.actionSystem;

import java.util.Objects;
import javax.swing.KeyStroke;

public final class KeyboardShortcut extends Shortcut {
    private final KeyStroke first;
    private final KeyStroke second;

    public KeyboardShortcut(KeyStroke first, KeyStroke second) {
        this.first = Objects.requireNonNull(first);
        this.second = second;
    }

    public static KeyboardShortcut fromString(String text) {
        var stroke = KeyStroke.getKeyStroke(Objects.requireNonNull(text));
        if (stroke == null) throw new IllegalArgumentException("Invalid keyboard shortcut: " + text);
        return new KeyboardShortcut(stroke, null);
    }

    public KeyStroke getFirstKeyStroke() { return first; }
    public KeyStroke getSecondKeyStroke() { return second; }
    @Override public boolean isKeyboard() { return true; }

    @Override public boolean startsWith(Shortcut prefix) {
        return prefix instanceof KeyboardShortcut key && first.equals(key.first)
                && (key.second == null || key.second.equals(second));
    }

    @Override public String toString() { return "[" + first + (second == null ? "" : ", " + second) + "]"; }

    @Override public boolean equals(Object other) {
        return other instanceof KeyboardShortcut shortcut && first.equals(shortcut.first)
                && Objects.equals(second, shortcut.second);
    }

    @Override public int hashCode() { return Objects.hash(first, second); }
}

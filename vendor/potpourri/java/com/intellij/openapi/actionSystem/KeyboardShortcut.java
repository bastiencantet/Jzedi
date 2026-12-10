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

    public KeyStroke getFirstKeyStroke() { return first; }
    public KeyStroke getSecondKeyStroke() { return second; }
    @Override public boolean isKeyboard() { return true; }

    @Override public boolean equals(Object other) {
        return other instanceof KeyboardShortcut shortcut && first.equals(shortcut.first)
                && Objects.equals(second, shortcut.second);
    }

    @Override public int hashCode() { return Objects.hash(first, second); }
}

package com.intellij.openapi.actionSystem;

import java.util.Objects;
import javax.swing.KeyStroke;

public class KeyboardModifierGestureShortcut extends Shortcut {
    private final KeyStroke stroke;
    private final KeyboardGestureAction.ModifierType type;

    public static Shortcut newInstance(KeyboardGestureAction.ModifierType type, KeyStroke stroke) {
        return new KeyboardModifierGestureShortcut(stroke, type);
    }

    protected KeyboardModifierGestureShortcut(KeyStroke stroke, KeyboardGestureAction.ModifierType type) {
        this.stroke = Objects.requireNonNull(stroke);
        this.type = Objects.requireNonNull(type);
    }

    public KeyStroke getStroke() { return stroke; }
    public KeyboardGestureAction.ModifierType getType() { return type; }
    @Override public boolean isKeyboard() { return true; }
    @Override public boolean startsWith(Shortcut prefix) { return equals(prefix); }
    @Override public boolean equals(Object other) {
        return other instanceof KeyboardModifierGestureShortcut key && type == key.type && stroke.equals(key.stroke);
    }
    @Override public int hashCode() { return Objects.hash(type, stroke); }
    @Override public String toString() { return type + " " + stroke; }
}

package com.intellij.openapi.actionSystem;

import static java.awt.event.InputEvent.*;

import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.Objects;

public class MouseShortcut extends Shortcut {
    public static final int BUTTON_WHEEL_UP = 143;
    public static final int BUTTON_WHEEL_DOWN = 142;
    private final int button;
    private final int modifiers;
    private final int clickCount;

    public static int getButton(MouseEvent event) {
        if (event instanceof MouseWheelEvent wheel)
            return wheel.getPreciseWheelRotation() > 0 ? BUTTON_WHEEL_DOWN : BUTTON_WHEEL_UP;
        return event.getButton();
    }

    @SuppressWarnings("deprecation")
    public MouseShortcut(int button, int modifiers, int clickCount) {
        if (clickCount < 1) throw new IllegalArgumentException("Expected at least one click");
        this.button = button;
        if ((modifiers & SHIFT_MASK) != 0) modifiers |= SHIFT_DOWN_MASK;
        if ((modifiers & CTRL_MASK) != 0) modifiers |= CTRL_DOWN_MASK;
        if ((modifiers & ALT_MASK) != 0) modifiers |= ALT_DOWN_MASK;
        if ((modifiers & META_MASK) != 0) modifiers |= META_DOWN_MASK;
        if ((modifiers & ALT_GRAPH_MASK) != 0) modifiers |= ALT_GRAPH_DOWN_MASK;
        this.modifiers = modifiers & (SHIFT_DOWN_MASK | CTRL_DOWN_MASK | ALT_DOWN_MASK | META_DOWN_MASK | ALT_GRAPH_DOWN_MASK);
        this.clickCount = clickCount;
    }

    public int getButton() { return button; }
    public int getModifiers() { return modifiers; }
    public int getClickCount() { return clickCount; }
    @Override public boolean isKeyboard() { return false; }
    @Override public boolean startsWith(Shortcut prefix) { return equals(prefix); }
    @Override public boolean equals(Object other) {
        return other instanceof MouseShortcut mouse && button == mouse.button
                && modifiers == mouse.modifiers && clickCount == mouse.clickCount;
    }
    @Override public int hashCode() { return Objects.hash(button, modifiers, clickCount); }
    @Override public String toString() { return "button=" + button + ", clicks=" + clickCount + ", modifiers=" + modifiers; }
}

package com.intellij.openapi.actionSystem;

public abstract class Shortcut {
    public static final Shortcut[] EMPTY_ARRAY = new Shortcut[0];
    public abstract boolean isKeyboard();
    public abstract boolean startsWith(Shortcut prefix);
}

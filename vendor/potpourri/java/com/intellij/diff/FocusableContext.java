package com.intellij.diff;

public interface FocusableContext {
    boolean isFocusedInWindow();
    void requestFocusInWindow();
}

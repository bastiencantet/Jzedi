package com.intellij.pom;

import com.intellij.util.IncorrectOperationException;

public interface Navigatable {
    Navigatable[] EMPTY_NAVIGATABLE_ARRAY = new Navigatable[0];

    default void navigate(boolean requestFocus) {
        throw new IncorrectOperationException("Navigation is unavailable for " + getClass().getName());
    }

    default boolean canNavigate() { return false; }
    default boolean canNavigateToSource() { return false; }
}

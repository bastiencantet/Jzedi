package com.intellij.pom;

public interface Navigatable {
    void navigate(boolean requestFocus);
    boolean canNavigate();
    boolean canNavigateToSource();
}

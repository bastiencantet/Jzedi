package com.intellij.openapi.actionSystem;

import java.awt.Insets;

public interface ActionButtonComponent {
    int NORMAL = 0;
    int POPPED = 1;
    int PUSHED = -1;
    int SELECTED = 2;

    int getPopState();
    int getWidth();
    int getHeight();
    Insets getInsets();
}

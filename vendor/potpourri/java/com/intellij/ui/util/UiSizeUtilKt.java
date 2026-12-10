package com.intellij.ui.util;

import javax.swing.JComponent;

public final class UiSizeUtilKt {
    private UiSizeUtilKt() {}

    public static int getMinimumWidth(JComponent component) {
        return component.getMinimumSize().width;
    }
}

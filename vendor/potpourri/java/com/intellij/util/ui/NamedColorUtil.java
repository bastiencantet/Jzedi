package com.intellij.util.ui;

import java.awt.Color;

public final class NamedColorUtil {
    private NamedColorUtil() {}

    public static Color getInactiveTextColor() { return UIUtil.getLabelDisabledForeground(); }
}

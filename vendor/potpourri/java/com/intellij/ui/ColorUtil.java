package com.intellij.ui;

import java.awt.Color;

public final class ColorUtil {
    private ColorUtil() {}

    public static String toHex(Color color) { return String.format("%06x", color.getRGB() & 0xFFFFFF); }
}

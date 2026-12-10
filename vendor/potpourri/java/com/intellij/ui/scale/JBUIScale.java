package com.intellij.ui.scale;

public final class JBUIScale {
    private JBUIScale() {}

    public static int scale(int logicalPixels) {
        // Swing components use logical coordinates; the native host scales its own pixels.
        return logicalPixels;
    }
}

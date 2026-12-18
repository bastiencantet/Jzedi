package com.intellij.ide.ui;

import java.awt.RenderingHints;

public enum AntialiasingType {
    SUBPIXEL("Subpixel", RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB),
    GREYSCALE("Greyscale", RenderingHints.VALUE_TEXT_ANTIALIAS_ON),
    OFF("Off", RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);

    private final String label;
    private final Object hint;
    AntialiasingType(String label, Object hint) { this.label = label; this.hint = hint; }
    public String getPresentableName() { return label; }
    @Override public String toString() { return label; }
    public static Object getAAHintForSwingComponent() { return getKeyForCurrentScope(false); }
    public static Object getKeyForCurrentScope(boolean editor) {
        var settings = UISettings.getShadowInstance();
        return editor ? settings.getEditorAAType().hint : settings.getIdeAAType().hint;
    }
}

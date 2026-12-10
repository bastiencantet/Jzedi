package com.intellij.openapi.editor.colors;

import java.awt.Color;
import java.util.Objects;

public final class ColorKey {
    private final String name;
    private final Color defaultColor;

    private ColorKey(String name, Color defaultColor) {
        this.name = Objects.requireNonNull(name);
        this.defaultColor = defaultColor;
    }

    public static ColorKey createColorKey(String name) { return createColorKey(name, null); }
    public static ColorKey createColorKey(String name, Color fallback) { return new ColorKey(name, fallback); }
    public String getExternalName() { return name; }
    public Color getDefaultColor() { return defaultColor; }
}

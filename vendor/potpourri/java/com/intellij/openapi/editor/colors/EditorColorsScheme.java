package com.intellij.openapi.editor.colors;

import java.awt.Color;

public interface EditorColorsScheme {
    String getName();
    Color getDefaultForeground();
    Color getDefaultBackground();
    default Color getColor(ColorKey key) {
        var color = javax.swing.UIManager.getColor(key.getExternalName());
        return color == null ? key.getDefaultColor() : color;
    }
}

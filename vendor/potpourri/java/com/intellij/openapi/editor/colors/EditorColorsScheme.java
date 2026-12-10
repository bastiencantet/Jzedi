package com.intellij.openapi.editor.colors;

import java.awt.Color;

public interface EditorColorsScheme {
    String getName();
    Color getDefaultForeground();
    Color getDefaultBackground();
}

package com.intellij.openapi.editor.colors;

import java.awt.Color;
import java.awt.Font;
import javax.swing.UIManager;

public interface EditorColorsScheme {
    String getName();
    Color getDefaultForeground();
    Color getDefaultBackground();
    default Font getFont(EditorFontType type) {
        Font font = type.console ? UIManager.getFont("Console.font") : null;
        if (font == null) font = UIManager.getFont("TextArea.font");
        if (font == null) font = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        return font.deriveFont(type.style);
    }

    default int getEditorFontSize() { return getFont(EditorFontType.PLAIN).getSize(); }
    default float getEditorFontSize2D() { return getFont(EditorFontType.PLAIN).getSize2D(); }

    default Color getColor(ColorKey key) {
        var color = javax.swing.UIManager.getColor(key.getExternalName());
        return color == null ? key.getDefaultColor() : color;
    }
}

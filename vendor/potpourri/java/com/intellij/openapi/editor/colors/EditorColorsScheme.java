package com.intellij.openapi.editor.colors;

import com.intellij.openapi.editor.markup.TextAttributes;
import java.awt.Color;
import java.awt.Font;
import javax.swing.UIManager;

public interface EditorColorsScheme extends TextAttributesScheme {
    String getName();
    Color getDefaultForeground();
    Color getDefaultBackground();
    @Override default TextAttributes getAttributes(TextAttributesKey key) {
        var attributes = key.getDefaultAttributes();
        return attributes == null ? null : attributes.clone();
    }

    default TextAttributes getAttributes(TextAttributesKey key, boolean useDefaults) {
        return getAttributes(key);
    }

    default Font getFont(EditorFontType type) {
        Font font = type.console ? UIManager.getFont("Console.font") : null;
        if (font == null) font = UIManager.getFont("TextArea.font");
        if (font == null) font = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        return font.deriveFont(type.style);
    }

    default int getEditorFontSize() { return getFont(EditorFontType.PLAIN).getSize(); }
    default float getEditorFontSize2D() { return getFont(EditorFontType.PLAIN).getSize2D(); }

    default void setAttributes(TextAttributesKey key, TextAttributes attributes) {
        throw new UnsupportedOperationException("This color scheme is read-only");
    }

    default void setColor(ColorKey key, Color color) {
        throw new UnsupportedOperationException("This color scheme is read-only");
    }

    default Color getColor(ColorKey key) {
        Color fallback = null;
        for (var candidate = key; candidate != null; candidate = candidate.getFallbackColorKey()) {
            var color = UIManager.getColor(candidate.getExternalName());
            if (color == null && candidate.getExternalName().equals("GUTTER_BACKGROUND"))
                color = UIManager.getColor("Editor.gutterBackground");
            if (color != null) return color;
            if (fallback == null) fallback = candidate.getDefaultColor();
        }
        return fallback;
    }
}

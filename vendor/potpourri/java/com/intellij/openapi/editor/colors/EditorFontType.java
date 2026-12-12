package com.intellij.openapi.editor.colors;

import java.awt.Font;

public enum EditorFontType {
    PLAIN(Font.PLAIN, false),
    BOLD(Font.BOLD, false),
    ITALIC(Font.ITALIC, false),
    BOLD_ITALIC(Font.BOLD | Font.ITALIC, false),
    CONSOLE_PLAIN(Font.PLAIN, true),
    CONSOLE_BOLD(Font.BOLD, true),
    CONSOLE_ITALIC(Font.ITALIC, true),
    CONSOLE_BOLD_ITALIC(Font.BOLD | Font.ITALIC, true);

    final int style;
    final boolean console;

    EditorFontType(int style, boolean console) {
        this.style = style;
        this.console = console;
    }

    public static EditorFontType getConsoleType(EditorFontType type) {
        if (type == null) return null;
        return switch (type) {
            case PLAIN -> CONSOLE_PLAIN;
            case BOLD -> CONSOLE_BOLD;
            case ITALIC -> CONSOLE_ITALIC;
            case BOLD_ITALIC -> CONSOLE_BOLD_ITALIC;
            default -> type;
        };
    }

    public static EditorFontType forJavaStyle(int style) {
        return switch (style) {
            case Font.BOLD -> BOLD;
            case Font.ITALIC -> ITALIC;
            case Font.BOLD | Font.ITALIC -> BOLD_ITALIC;
            default -> PLAIN;
        };
    }

    public static Font getGlobalPlainFont() { return PLAIN.getGlobalFont(); }

    public Font getGlobalFont() {
        return EditorColorsManager.getInstance().getGlobalScheme().getFont(this);
    }
}

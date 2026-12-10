package com.intellij.ui;

import java.awt.Color;
import java.awt.Font;

public final class SimpleTextAttributes {
    public static final int STYLE_PLAIN = Font.PLAIN;
    public static final int STYLE_BOLD = Font.BOLD;
    public static final int STYLE_ITALIC = Font.ITALIC;
    public static final int STYLE_UNDERLINE = 16;
    public static final int STYLE_SMALLER = 128;

    public static final SimpleTextAttributes REGULAR_ATTRIBUTES = new SimpleTextAttributes(STYLE_PLAIN, null);
    public static final SimpleTextAttributes REGULAR_BOLD_ATTRIBUTES = new SimpleTextAttributes(STYLE_BOLD, null);
    public static final SimpleTextAttributes REGULAR_ITALIC_ATTRIBUTES = new SimpleTextAttributes(STYLE_ITALIC, null);
    public static final SimpleTextAttributes GRAYED_ATTRIBUTES = new SimpleTextAttributes(STYLE_PLAIN, JBColor.GRAY);
    public static final SimpleTextAttributes GRAY_ATTRIBUTES = GRAYED_ATTRIBUTES;
    public static final SimpleTextAttributes GRAYED_ITALIC_ATTRIBUTES = new SimpleTextAttributes(STYLE_ITALIC, JBColor.GRAY);
    public static final SimpleTextAttributes GRAYED_SMALL_ATTRIBUTES = new SimpleTextAttributes(STYLE_SMALLER, JBColor.GRAY);
    public static final SimpleTextAttributes GRAY_SMALL_ATTRIBUTES = GRAYED_SMALL_ATTRIBUTES;
    public static final SimpleTextAttributes LINK_PLAIN_ATTRIBUTES = new SimpleTextAttributes(STYLE_PLAIN, JBColor.BLUE);
    public static final SimpleTextAttributes LINK_ATTRIBUTES = new SimpleTextAttributes(STYLE_UNDERLINE, JBColor.BLUE);
    public static final SimpleTextAttributes ERROR_ATTRIBUTES = new SimpleTextAttributes(STYLE_PLAIN, JBColor.RED);
    public static final SimpleTextAttributes SIMPLE_CELL_ATTRIBUTES = REGULAR_ATTRIBUTES;

    private final Color background;
    private final Color foreground;
    private final Color wave;
    private final int style;

    public SimpleTextAttributes(int style, Color foreground) { this(null, foreground, null, style); }

    public SimpleTextAttributes(Color background, Color foreground, Color wave, int style) {
        this.background = background;
        this.foreground = foreground;
        this.wave = wave;
        this.style = style;
    }

    public Color getBgColor() { return background; }
    public Color getFgColor() { return foreground; }
    public Color getWaveColor() { return wave; }
    public int getStyle() { return style; }
    public int getFontStyle() { return style & (Font.BOLD | Font.ITALIC); }
    public boolean isSmaller() { return (style & STYLE_SMALLER) != 0; }
}

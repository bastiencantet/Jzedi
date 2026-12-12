package com.intellij.ui.dsl.listCellRenderer;

import com.intellij.ui.SimpleTextAttributes;
import java.awt.Color;
import java.awt.Font;

public class LcrTextInitParams extends LcrInitParams {
    private final Color greyForeground;
    private Color foreground;
    private Font font;
    private SimpleTextAttributes attributes;

    public LcrTextInitParams(Color greyForeground) { this.greyForeground = greyForeground; }
    public final Color getGreyForeground() { return greyForeground; }
    public final Color getForeground() { return foreground; }
    public final void setForeground(Color foreground) { this.foreground = foreground; }
    public final Font getFont() { return font; }
    public final void setFont(Font font) { this.font = font; }
    public final SimpleTextAttributes getAttributes() { return attributes; }
    public final void setAttributes(SimpleTextAttributes attributes) { this.attributes = attributes; }
}

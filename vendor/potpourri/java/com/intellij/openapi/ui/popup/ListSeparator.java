package com.intellij.openapi.ui.popup;

import javax.swing.Icon;

public class ListSeparator {
    private final String text;
    private final Icon icon;

    public ListSeparator() { this(null); }
    public ListSeparator(String text) { this(text, null); }
    public ListSeparator(String text, Icon icon) { this.text = text; this.icon = icon; }
    public String getText() { return text; }
    public Icon getIcon() { return icon; }
}

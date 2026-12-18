package com.intellij.openapi.ui.popup;

import javax.swing.Icon;

public class IconButton extends ActiveIcon {
    private final String tooltip;
    private Icon hovered;

    public IconButton(String tooltip, Icon regular) { this(tooltip, regular, regular); }
    public IconButton(String tooltip, Icon regular, Icon hovered) { this(tooltip, regular, hovered, regular); }
    public IconButton(String tooltip, Icon regular, Icon hovered, Icon inactive) {
        super(regular, inactive);
        this.tooltip = tooltip;
        this.hovered = hovered;
    }
    public void setIcons(Icon regular, Icon hovered, Icon inactive) { super.setIcons(regular, inactive); this.hovered = hovered; }
    public Icon getHovered() { return hovered; }
    public String getTooltip() { return tooltip; }
}

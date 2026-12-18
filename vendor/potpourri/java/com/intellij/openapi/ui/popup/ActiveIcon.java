package com.intellij.openapi.ui.popup;

import java.awt.Component;
import java.awt.Graphics;
import java.util.Objects;
import javax.swing.Icon;

public class ActiveIcon implements Icon {
    private Icon regular;
    private Icon inactive;
    private boolean active = true;

    public ActiveIcon(Icon icon) { this(icon, icon); }
    public ActiveIcon(Icon regular, Icon inactive) { setIcons(regular, inactive); }
    protected ActiveIcon(ActiveIcon source) { this(source.regular, source.inactive); active = source.active; }
    protected void setIcons(Icon regular, Icon inactive) {
        this.regular = Objects.requireNonNull(regular);
        this.inactive = inactive == null ? regular : inactive;
    }
    public Icon getRegular() { return regular; }
    public Icon getInactive() { return inactive; }
    public void setActive(boolean active) { this.active = active; }
    private Icon current() { return active ? regular : inactive; }
    @Override public int getIconWidth() { return current().getIconWidth(); }
    @Override public int getIconHeight() { return current().getIconHeight(); }
    @Override public void paintIcon(Component component, Graphics graphics, int x, int y) { current().paintIcon(component, graphics, x, y); }
}

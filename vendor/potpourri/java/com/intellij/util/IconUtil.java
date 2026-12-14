package com.intellij.util;

import java.awt.Component;
import java.awt.Graphics;
import javax.swing.Icon;

public final class IconUtil {
    private IconUtil() {}

    public static Icon toSize(Icon icon, int width, int height) {
        return new FixedSizeIcon(icon, width, height);
    }

    private record FixedSizeIcon(Icon icon, int width, int height) implements Icon {
        @Override public int getIconWidth() { return width; }
        @Override public int getIconHeight() { return height; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            if (icon == null) return;
            int left = x + (width - icon.getIconWidth()) / 2;
            int top = y + (height - icon.getIconHeight()) / 2;
            icon.paintIcon(component, graphics, left, top);
        }
    }
}

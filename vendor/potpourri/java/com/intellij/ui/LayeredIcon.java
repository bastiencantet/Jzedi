package com.intellij.ui;

import java.awt.Component;
import java.awt.Graphics;
import java.util.function.Supplier;
import javax.swing.Icon;

public final class LayeredIcon implements Icon {
    public static final Companion Companion = new Companion();
    public static final class Companion {
        public LayeredIcon layeredIcon(Supplier<Icon[]> layers) { return new LayeredIcon(layers); }
        public LayeredIcon layeredIcon(Icon... layers) {
            var icons = layers.clone();
            return new LayeredIcon(() -> icons);
        }
    }
    private final Supplier<Icon[]> layers;
    private LayeredIcon(Supplier<Icon[]> layers) { this.layers = layers; }
    public int getIconWidth() { return java.util.Arrays.stream(layers.get()).filter(java.util.Objects::nonNull).mapToInt(Icon::getIconWidth).max().orElse(0); }
    public int getIconHeight() { return java.util.Arrays.stream(layers.get()).filter(java.util.Objects::nonNull).mapToInt(Icon::getIconHeight).max().orElse(0); }
    public void paintIcon(Component c, Graphics g, int x, int y) {
        for (Icon layer : layers.get()) if (layer != null) layer.paintIcon(c, g, x, y);
    }
}

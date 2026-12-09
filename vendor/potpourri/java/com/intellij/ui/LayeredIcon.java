package com.intellij.ui;

import java.awt.Component;
import java.awt.Graphics;
import java.util.function.Supplier;
import javax.swing.Icon;

public final class LayeredIcon implements Icon {
    public static final Companion Companion = new Companion();
    public static final class Companion {
        public LayeredIcon layeredIcon(Supplier<Icon[]> layers) { return new LayeredIcon(layers); }
    }
    private final Supplier<Icon[]> layers;
    private LayeredIcon(Supplier<Icon[]> layers) { this.layers = layers; }
    public int getIconWidth() { return java.util.Arrays.stream(layers.get()).mapToInt(Icon::getIconWidth).max().orElse(0); }
    public int getIconHeight() { return java.util.Arrays.stream(layers.get()).mapToInt(Icon::getIconHeight).max().orElse(0); }
    public void paintIcon(Component c, Graphics g, int x, int y) {
        for (Icon layer : layers.get()) layer.paintIcon(c, g, x, y);
    }
}

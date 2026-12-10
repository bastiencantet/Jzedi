package com.intellij.ui;

import java.awt.Component;
import java.awt.Graphics;
import java.util.function.Supplier;
import javax.swing.Icon;
import javax.swing.SwingConstants;

public final class LayeredIcon implements Icon {
    public static final Companion Companion = new Companion();
    public static final class Companion {
        public LayeredIcon layeredIcon(Supplier<Icon[]> layers) { return new LayeredIcon(layers); }
        public LayeredIcon layeredIcon(Icon... layers) {
            var icon = new LayeredIcon(layers.length);
            for (int i = 0; i < layers.length; i++) icon.setIcon(layers[i], i);
            return icon;
        }
    }
    private final Supplier<Icon[]> layers;
    private final Icon[] fixed;
    private final int[] placement;

    private LayeredIcon(Supplier<Icon[]> layers) {
        this.layers = layers;
        fixed = null;
        placement = null;
    }

    public LayeredIcon(int size) {
        fixed = new Icon[size];
        placement = new int[size];
        java.util.Arrays.fill(placement, SwingConstants.NORTH_WEST);
        layers = () -> fixed;
    }

    public void setIcon(Icon icon, int layer) { setIcon(icon, layer, SwingConstants.NORTH_WEST); }

    public void setIcon(Icon icon, int layer, int anchor) {
        if (fixed == null) throw new UnsupportedOperationException("Supplied icon layers are read-only");
        fixed[layer] = icon;
        placement[layer] = anchor;
    }

    public int getIconWidth() { return java.util.Arrays.stream(layers.get()).filter(java.util.Objects::nonNull).mapToInt(Icon::getIconWidth).max().orElse(0); }
    public int getIconHeight() { return java.util.Arrays.stream(layers.get()).filter(java.util.Objects::nonNull).mapToInt(Icon::getIconHeight).max().orElse(0); }

    public void paintIcon(Component c, Graphics g, int x, int y) {
        Icon[] current = layers.get();
        if (placement == null) {
            for (var layer : current) if (layer != null) layer.paintIcon(c, g, x, y);
            return;
        }
        int width = getIconWidth(), height = getIconHeight();
        for (int i = 0; i < current.length; i++) {
            var layer = current[i];
            if (layer == null) continue;
            int xSpace = width - layer.getIconWidth(), ySpace = height - layer.getIconHeight();
            int left = switch (placement[i]) {
                case SwingConstants.NORTH_EAST, SwingConstants.EAST, SwingConstants.SOUTH_EAST -> xSpace;
                case SwingConstants.NORTH_WEST, SwingConstants.WEST, SwingConstants.SOUTH_WEST -> 0;
                default -> xSpace / 2;
            };
            int top = switch (placement[i]) {
                case SwingConstants.SOUTH_WEST, SwingConstants.SOUTH, SwingConstants.SOUTH_EAST -> ySpace;
                case SwingConstants.NORTH_WEST, SwingConstants.NORTH, SwingConstants.NORTH_EAST -> 0;
                default -> ySpace / 2;
            };
            layer.paintIcon(c, g, x + left, y + top);
        }
    }
}

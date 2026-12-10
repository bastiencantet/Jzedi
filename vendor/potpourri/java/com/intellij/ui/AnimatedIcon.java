package com.intellij.ui;

import com.intellij.openapi.util.Key;
import javax.swing.Icon;
import java.awt.Component;
import java.awt.Graphics;

public class AnimatedIcon implements Icon {
    public static final Key<Boolean> ANIMATION_IN_RENDERER_ALLOWED = Key.create("animation.in.renderer.allowed");

    public static final class Default extends AnimatedIcon {
        public static final AnimatedIcon INSTANCE = new Default();
        public Default() { super(100, javax.swing.UIManager.getIcon("OptionPane.informationIcon")); }
    }
    private final Icon[] frames;
    private final int delay;
    public AnimatedIcon(int delay, Icon... frames) {
        this.frames = frames.clone();
        this.delay = Math.max(1, delay);
    }
    public int getIconWidth() { return frames[0].getIconWidth(); }
    public int getIconHeight() { return frames[0].getIconHeight(); }
    public void paintIcon(Component c, Graphics g, int x, int y) {
        frames[(int)((System.currentTimeMillis() / delay) % frames.length)].paintIcon(c, g, x, y);
    }
}

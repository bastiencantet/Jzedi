package com.intellij.ui;

import javax.swing.Icon;
import java.awt.Component;
import java.awt.Graphics;

public class AnimatedIcon implements Icon {
    public static final class Default {
        public static final AnimatedIcon INSTANCE = new AnimatedIcon(100, javax.swing.UIManager.getIcon("OptionPane.informationIcon"));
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

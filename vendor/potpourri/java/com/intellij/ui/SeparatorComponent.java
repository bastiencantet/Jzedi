package com.intellij.ui;

import java.awt.Color;
import java.awt.Dimension;
import javax.swing.JSeparator;

public class SeparatorComponent extends JSeparator {
    public SeparatorComponent(int thickness, Color foreground, Color background) {
        setForeground(foreground);
        setBackground(background);
        setPreferredSize(new Dimension(0, Math.max(1, thickness)));
    }
}

package com.intellij.uiDesigner.core;

import java.awt.Dimension;
import javax.swing.JComponent;

public final class Spacer extends JComponent {
    @Override public Dimension getMinimumSize() { return new Dimension(); }
    @Override public Dimension getPreferredSize() { return new Dimension(); }
    @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE); }
}

package com.intellij.openapi.ui;

import java.awt.LayoutManager;
import javax.swing.JPanel;

public abstract class Divider extends JPanel {
    public Divider(LayoutManager layout) { super(layout); }
    public abstract void setResizeEnabled(boolean enabled);
    public abstract void setSwitchOrientationEnabled(boolean enabled);
    public abstract void setOrientation(boolean vertical);
}

package com.intellij.ui;

import java.awt.BorderLayout;
import javax.swing.JPanel;

public final class TabbedPaneWrapper {
    private TabbedPaneWrapper() {}

    public static final class TabWrapper extends JPanel {
        public TabWrapper() { super(new BorderLayout()); }
    }
}

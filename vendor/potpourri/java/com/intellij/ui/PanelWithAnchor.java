package com.intellij.ui;

import javax.swing.JComponent;

public interface PanelWithAnchor extends AnchorableComponent {
    default JComponent getOwnAnchor() { return getAnchor(); }
}

package com.intellij.ui;

import javax.swing.JComponent;

public interface AnchorableComponent {
    JComponent getAnchor();
    void setAnchor(JComponent anchor);
}

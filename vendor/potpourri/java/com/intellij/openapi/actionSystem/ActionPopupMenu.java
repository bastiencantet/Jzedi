package com.intellij.openapi.actionSystem;

import javax.swing.JComponent;
import javax.swing.JPopupMenu;

public interface ActionPopupMenu {
    JPopupMenu getComponent();
    void setTargetComponent(JComponent target);
}

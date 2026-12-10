package com.intellij.openapi.actionSystem;

import java.awt.Dimension;
import javax.swing.JComponent;

public interface ActionToolbar {
    Dimension DEFAULT_MINIMUM_BUTTON_SIZE = new Dimension(22, 22);
    JComponent getComponent();
    void setTargetComponent(JComponent target);
    void updateActionsImmediately();
    void setLayoutPolicy(int policy);
}

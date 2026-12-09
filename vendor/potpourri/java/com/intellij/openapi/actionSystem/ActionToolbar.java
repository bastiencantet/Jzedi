package com.intellij.openapi.actionSystem;

import javax.swing.JComponent;

public interface ActionToolbar {
    JComponent getComponent();
    void setTargetComponent(JComponent target);
    void updateActionsImmediately();
    void setLayoutPolicy(int policy);
}

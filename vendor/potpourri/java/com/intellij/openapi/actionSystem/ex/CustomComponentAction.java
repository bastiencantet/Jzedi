package com.intellij.openapi.actionSystem.ex;

import com.intellij.openapi.actionSystem.Presentation;
import javax.swing.JComponent;

public interface CustomComponentAction {
    JComponent createCustomComponent(Presentation presentation, String place);
    default void updateCustomComponent(JComponent component, Presentation presentation) {}
}

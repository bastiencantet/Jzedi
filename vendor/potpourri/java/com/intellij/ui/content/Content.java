package com.intellij.ui.content;
import javax.swing.JComponent;

public interface Content extends com.intellij.openapi.util.UserDataHolder {
    JComponent getComponent();
    String getDisplayName();
}

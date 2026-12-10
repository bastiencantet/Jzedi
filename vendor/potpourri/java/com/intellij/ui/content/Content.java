package com.intellij.ui.content;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.util.UserDataHolder;
import javax.swing.JComponent;

public interface Content extends UserDataHolder, Disposable {
    JComponent getComponent();
    void setComponent(JComponent component);
    String getDisplayName();
    boolean isCloseable();
    void setCloseable(boolean closeable);
    JComponent getPreferredFocusableComponent();
    void setPreferredFocusableComponent(JComponent component);
    void setActions(ActionGroup actions, String place, JComponent context);
    ActionGroup getActions();
    String getPlace();
    JComponent getActionsContextComponent();
}

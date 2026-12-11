package com.intellij.ui.content;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.util.UserDataHolder;
import javax.swing.JComponent;

public interface Content extends UserDataHolder, Disposable {
    JComponent getComponent();
    void setComponent(JComponent component);
    void setDisposer(Disposable disposer);
    void setShouldDisposeContent(boolean value);
    String getDisplayName();
    void setDisplayName(String name);
    default String getTabName() { return getDisplayName(); }
    void setTabName(String name);
    boolean isCloseable();
    void setCloseable(boolean closeable);
    JComponent getPreferredFocusableComponent();
    void setPreferredFocusableComponent(JComponent component);
    void setActions(ActionGroup actions, String place, JComponent context);
    ActionGroup getActions();
    String getPlace();
    JComponent getActionsContextComponent();
}

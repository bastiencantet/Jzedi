package com.intellij.ui.switcher;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DataKey;

import java.util.List;
import javax.swing.JComponent;

public interface QuickActionProvider {
    DataKey<QuickActionProvider> KEY = DataKey.create("quickActionProvider");

    List<AnAction> getActions(boolean originalProvider);
    JComponent getComponent();
}

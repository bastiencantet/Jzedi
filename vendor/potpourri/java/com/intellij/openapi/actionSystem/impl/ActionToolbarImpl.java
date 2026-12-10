package com.intellij.openapi.actionSystem.impl;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.SwingActionToolbar;

public class ActionToolbarImpl extends SwingActionToolbar {
    public ActionToolbarImpl(String place, ActionGroup group, boolean horizontal) {
        super(place, group, horizontal);
    }
}

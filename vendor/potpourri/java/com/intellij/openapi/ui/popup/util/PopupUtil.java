package com.intellij.openapi.ui.popup.util;

import com.intellij.openapi.actionSystem.ActionButtonComponent;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.ui.popup.JBPopup;

public final class PopupUtil {
    private PopupUtil() {}

    public static void showForActionButtonEvent(JBPopup popup, AnActionEvent event) {
        var input = event.getInputEvent();
        var component = input == null ? null : input.getComponent();
        if (component == null) {
            popup.showInFocusCenter();
        } else if (component instanceof ActionButtonComponent) {
            popup.showUnderneathOf(component);
        } else {
            popup.showInCenterOf(component);
        }
    }
}

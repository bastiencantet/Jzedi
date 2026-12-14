package com.intellij.openapi.actionSystem.ex;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.actionSystem.SwingActionToolbar;
import javax.swing.JComponent;

public abstract class ComboBoxAction extends ActionGroup {
    protected ComboBoxAction() { setPopup(true); }

    protected abstract DefaultActionGroup createPopupActionGroup(JComponent component);

    @Override public AnAction[] getChildren(AnActionEvent event) {
        var context = event == null ? null : event.getData(PlatformCoreDataKeys.CONTEXT_COMPONENT);
        var group = createPopupActionGroup(context instanceof JComponent component ? component : null);
        return SwingActionToolbar.popupChildren(group, event);
    }
}

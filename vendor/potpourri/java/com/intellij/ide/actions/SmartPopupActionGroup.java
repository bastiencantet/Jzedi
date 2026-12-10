package com.intellij.ide.actions;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.project.DumbAware;

public class SmartPopupActionGroup extends DefaultActionGroup implements DumbAware {
    protected int getChildrenCountThreshold() { return 1; }

    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override public void update(AnActionEvent event) {
        var session = event.getUpdateSession();
        int visible = 0;
        for (AnAction child : session.expandedChildren(this)) {
            if (!(child instanceof Separator) && session.presentation(child).isVisible()) visible++;
            if (visible > getChildrenCountThreshold()) break;
        }
        if (visible == 0) event.getPresentation().setEnabledAndVisible(false);
        event.getPresentation().setPopupGroup(visible > getChildrenCountThreshold());
    }
}

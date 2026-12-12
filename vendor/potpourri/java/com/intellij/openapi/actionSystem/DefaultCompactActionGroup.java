package com.intellij.openapi.actionSystem;

import com.intellij.openapi.actionSystem.ex.ActionUtil;

public class DefaultCompactActionGroup extends DefaultActionGroup {
    public DefaultCompactActionGroup() {}
    public DefaultCompactActionGroup(AnAction... actions) { super(actions); }
    public DefaultCompactActionGroup(String name, boolean popup) { super(name, popup); }

    @Override public Presentation createTemplatePresentation() {
        var presentation = super.createTemplatePresentation();
        presentation.putClientProperty(ActionUtil.HIDE_DISABLED_CHILDREN, true);
        return presentation;
    }
}

package com.intellij.openapi.project;

import com.intellij.openapi.actionSystem.AnAction;
import javax.swing.Icon;

public abstract class DumbAwareAction extends AnAction implements DumbAware {
    protected DumbAwareAction() {}
    protected DumbAwareAction(String text) { super(text); }
    protected DumbAwareAction(Icon icon) { super(icon); }
    protected DumbAwareAction(String text, String description, Icon icon) { super(text, description, icon); }
}

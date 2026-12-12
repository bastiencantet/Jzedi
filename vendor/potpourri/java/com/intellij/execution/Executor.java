package com.intellij.execution;

import com.intellij.openapi.project.Project;
import javax.swing.Icon;

public abstract class Executor {
    public abstract String getId();
    public abstract String getToolWindowId();
    public abstract String getActionName();
    public abstract String getStartActionText();
    public abstract String getDescription();
    public abstract String getContextActionId();
    public abstract String getHelpId();
    public abstract Icon getIcon();
    public Icon getToolWindowIcon() { return getIcon(); }
    public Icon getDisabledIcon() { return getIcon(); }
    public Icon getRerunIcon() { return getIcon(); }
    public String getStartActionText(String name) { return getStartActionText() + " " + name; }
    public boolean isApplicable(Project project) { return !project.isDisposed(); }
    public boolean isSupportedOnTarget() { return true; }
}

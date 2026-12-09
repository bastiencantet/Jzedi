package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;
import javax.swing.JComponent;
import potpourri.Bridge;

public abstract class DialogWrapper {
    private String title = "Plugin";
    private JComponent center;
    protected DialogWrapper(Project project) {}
    protected DialogWrapper(Project project, boolean canBeParent) {}
    protected DialogWrapper(boolean canBeParent) {}
    protected abstract JComponent createCenterPanel();
    protected void init() { center = createCenterPanel(); }
    public void setTitle(String title) { this.title = title; }
    public String getTitle() { return title; }
    public void show() { Bridge.show(title, center); }
}

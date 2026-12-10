package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;
import javax.swing.JComponent;
import potpourri.Bridge;

public abstract class DialogWrapper {
    private String title = "Plugin";
    private JComponent center;
    private boolean accepted, okEnabled = true;
    protected DialogWrapper(Project project) {}
    protected DialogWrapper(Project project, boolean canBeParent) {}
    protected DialogWrapper(boolean canBeParent) {}
    protected abstract JComponent createCenterPanel();
    protected void init() { center = createCenterPanel(); }
    public void setTitle(String title) { this.title = title; }
    public String getTitle() { return title; }
    public boolean showAndGet() {
        accepted = false;
        if (!okEnabled) throw new UnsupportedOperationException("Dialog requires changes before confirmation");
        if (Bridge.confirm(title, center)) doOKAction();
        else doCancelAction();
        return accepted;
    }
    protected void doOKAction() { accepted = true; }
    public void doCancelAction() { accepted = false; }
    public boolean isOK() { return accepted; }
    public void setOKActionEnabled(boolean enabled) { okEnabled = enabled; }
    public void show() { Bridge.show(title, center); }
}

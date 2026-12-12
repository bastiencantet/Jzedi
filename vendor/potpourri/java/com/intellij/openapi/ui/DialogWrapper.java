package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;
import java.util.Objects;
import javax.swing.JComponent;
import potpourri.Bridge;

public abstract class DialogWrapper {
    private String title = "Plugin";
    private String okButtonText = "OK";
    private String cancelButtonText = "Cancel";
    private JComponent center;
    private boolean accepted, okEnabled = true;
    private final Project project;
    protected DialogWrapper(Project project) { this.project = project; }
    protected DialogWrapper(Project project, boolean canBeParent) { this(project); }
    protected DialogWrapper(boolean canBeParent) { this(null); }
    public final Project bridgeOwnerProject() { return project; }
    protected abstract JComponent createCenterPanel();
    protected void init() { center = createCenterPanel(); }
    public void pack() {
        if (center != null) {
            center.revalidate();
            center.repaint();
        }
    }
    public void setTitle(String title) { this.title = title; }
    public String getTitle() { return title; }
    public void setOKButtonText(String text) { okButtonText = Objects.requireNonNull(text); }
    public void setCancelButtonText(String text) { cancelButtonText = Objects.requireNonNull(text); }
    public String getCancelButtonText() { return cancelButtonText; }
    public boolean showAndGet() {
        accepted = false;
        if (!Bridge.confirm(this, center, () -> {
            doOKAction();
            return accepted;
        })) doCancelAction();
        return accepted;
    }
    protected void doOKAction() { accepted = true; }
    public void doCancelAction() { accepted = false; }
    public boolean isOK() { return accepted; }
    public boolean isOKActionEnabled() { return okEnabled; }
    public void setOKActionEnabled(boolean enabled) { okEnabled = enabled; }
    public String getOKButtonText() { return okButtonText; }
    public void show() { Bridge.show(title, center); }
}

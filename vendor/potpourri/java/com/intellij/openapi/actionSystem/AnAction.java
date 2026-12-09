package com.intellij.openapi.actionSystem;

public abstract class AnAction {
    private final Presentation presentation = new Presentation();
    public Presentation getTemplatePresentation() { return presentation; }
    public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    protected AnAction() {}
    protected AnAction(String text) { presentation.setText(text); }
    public void update(AnActionEvent event) {}
    public abstract void actionPerformed(AnActionEvent event);
}

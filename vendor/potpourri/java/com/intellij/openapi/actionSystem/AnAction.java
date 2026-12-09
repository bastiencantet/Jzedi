package com.intellij.openapi.actionSystem;

public abstract class AnAction {
    protected AnAction() {}
    protected AnAction(String text) {}
    public abstract void actionPerformed(AnActionEvent event);
}

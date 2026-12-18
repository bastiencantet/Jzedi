package com.intellij.execution.actions;

import com.intellij.execution.impl.ExecutionManagerImpl;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.project.DumbAwareAction;
import java.util.function.Supplier;

public class StopProcessAction extends DumbAwareAction {
    private volatile ProcessHandler handler;

    public StopProcessAction(String text, String description, ProcessHandler handler) {
        this(() -> text, () -> description, handler);
    }
    public StopProcessAction(Supplier<String> text, Supplier<String> description, ProcessHandler handler) {
        super(text, description);
        this.handler = handler;
    }
    public void setProcessHandler(ProcessHandler value) { handler = value; }
    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public void update(AnActionEvent event) { update(event.getPresentation(), getTemplatePresentation(), handler); }
    public static void update(Presentation presentation, Presentation original, ProcessHandler handler) {
        presentation.setEnabled(handler != null && !handler.isProcessTerminated());
        presentation.setText(original.getText());
    }
    @Override public void actionPerformed(AnActionEvent event) { stopProcess(handler); }
    public static void stopProcess(ProcessHandler handler) { ExecutionManagerImpl.stopProcess(handler); }
}

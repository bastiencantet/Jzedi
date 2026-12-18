package com.intellij.execution.ui.actions;

import com.intellij.execution.Executor;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunContentManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;

public class CloseAction extends AnAction implements DumbAware {
    private final Executor executor;
    private final RunContentDescriptor descriptor;
    private final Project project;

    public CloseAction(Executor executor, RunContentDescriptor descriptor, Project project) {
        super("Close");
        this.executor = executor;
        this.descriptor = descriptor;
        this.project = project;
    }
    @Override public void actionPerformed(AnActionEvent event) { perform(); }
    public void perform() { if (!project.isDisposed()) RunContentManager.getInstance(project).removeRunContent(executor, descriptor); }
    public RunContentDescriptor getContentDescriptor() { return descriptor; }
    public Executor getExecutor() { return executor; }
    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public void update(AnActionEvent event) {
        var handler = descriptor.getProcessHandler();
        event.getPresentation().setEnabled(!project.isDisposed() && !descriptor.isDisposed()
                && (handler == null || handler.isProcessTerminated() || handler.detachIsDefault() || handler.isSilentlyDestroyOnClose()));
    }
}

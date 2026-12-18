package com.intellij.execution.ui;

import com.intellij.execution.Executor;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.util.messages.Topic;
import java.util.Collection;
import java.util.List;

public interface RunContentManager {
    Topic<RunContentWithExecutorListener> TOPIC = Topic.create("Run content", RunContentWithExecutorListener.class,
            Topic.BroadcastDirection.NONE);

    static RunContentManager getInstance(Project project) {
        if (!ScopedRunContentManager.owns(project)) throw new IllegalStateException("The run project is closed or belongs to another worker");
        return project.getService(ScopedRunContentManager.class);
    }
    static RunContentManager getInstanceIfCreated(Project project) {
        return ScopedRunContentManager.owns(project)
                ? ApplicationManager.projectServiceIfCreated(ScopedRunContentManager.class, project) : null;
    }

    void registerRunContentDescriptor(RunContentDescriptor descriptor);
    Collection<RunContentDescriptor> getRunContentDescriptors();
    RunContentDescriptor getSelectedContent();
    List<RunContentDescriptor> getAllDescriptors();
    RunContentDescriptor getReuseContent(ExecutionEnvironment environment);
    RunContentDescriptor findContentDescriptor(Executor executor, ProcessHandler handler);
    void showRunContent(Executor executor, RunContentDescriptor descriptor, RunContentDescriptor reuse);
    void showRunContent(Executor executor, RunContentDescriptor descriptor);
    void hideRunContent(Executor executor, RunContentDescriptor descriptor);
    boolean removeRunContent(Executor executor, RunContentDescriptor descriptor);
    void toFrontRunContent(Executor executor, RunContentDescriptor descriptor);
    void toFrontRunContent(Executor executor, ProcessHandler handler);
    ToolWindow getToolWindowByDescriptor(RunContentDescriptor descriptor);
    void selectRunContent(RunContentDescriptor descriptor);
    default String getContentDescriptorToolWindowId(ExecutionEnvironment environment) {
        return getToolWindowIdByEnvironment(environment);
    }
    String getContentDescriptorToolWindowId(RunConfiguration configuration);
    String getToolWindowIdByEnvironment(ExecutionEnvironment environment);
}

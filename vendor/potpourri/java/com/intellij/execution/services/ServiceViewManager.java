package com.intellij.execution.services;

import com.intellij.openapi.project.Project;
import org.jetbrains.concurrency.Promise;
import potpourri.ServicesWindow;

public interface ServiceViewManager {
    static ServiceViewManager getInstance(Project project) { return ServicesWindow.manager(project); }
    Promise<Void> select(Object service, Class<?> contributor, boolean activate, boolean focus);
    Promise<Void> expand(Object service, Class<?> contributor);
    Promise<Void> extract(Object service, Class<?> contributor);
    String getToolWindowId(Class<?> contributor);
}

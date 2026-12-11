package com.intellij.openapi.startup;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;

/** Dispatches work after synchronous initialization of the owning project window. */
public final class StartupManager {
    private final Project project;

    private StartupManager(Project project) { this.project = project; }

    public static StartupManager getInstance(Project project) {
        return project.getService(StartupManager.class);
    }

    public void runAfterOpened(Runnable operation) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) operation.run();
        });
    }
}

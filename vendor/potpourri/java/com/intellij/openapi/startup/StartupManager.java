package com.intellij.openapi.startup;

import com.intellij.openapi.project.Project;
import kotlinx.coroutines.Job;

public abstract class StartupManager {
    public static StartupManager getInstance(Project project) { return project.getService(StartupManager.class); }
    public abstract void registerStartupActivity(Runnable operation);
    public abstract void registerPostStartupActivity(Runnable operation);
    public abstract void runAfterOpened(Runnable operation);
    public abstract boolean postStartupActivityPassed();
    public abstract void runWhenProjectIsInitialized(Runnable operation);
    public abstract Job getAllActivitiesPassedFuture();
}

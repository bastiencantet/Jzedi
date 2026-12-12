package com.intellij.execution.runners;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.Executor;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunProfileState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import java.util.concurrent.atomic.AtomicLong;

public final class ExecutionEnvironment extends UserDataHolderBase {
    private static final AtomicLong IDS = new AtomicLong();
    private final Executor executor;
    private final ProgramRunner<?> runner;
    private final RunnerAndConfigurationSettings settings;
    private final Project project;
    private long executionId = IDS.incrementAndGet();

    public ExecutionEnvironment(
            Executor executor, ProgramRunner<?> runner, RunnerAndConfigurationSettings settings, Project project) {
        this.executor = executor;
        this.runner = runner;
        this.settings = settings;
        this.project = project;
    }

    public Project getProject() { return project; }
    public Executor getExecutor() { return executor; }
    public ProgramRunner<?> getRunner() { return runner; }
    public RunnerAndConfigurationSettings getRunnerAndConfigurationSettings() { return settings; }
    public RunProfile getRunProfile() { return settings.getConfiguration(); }
    public RunProfileState getState() throws ExecutionException { return getRunProfile().getState(executor, this); }
    public long getExecutionId() { return executionId; }
    public void setExecutionId(long value) { executionId = value; }
    public long assignNewExecutionId() { return executionId = IDS.incrementAndGet(); }
}

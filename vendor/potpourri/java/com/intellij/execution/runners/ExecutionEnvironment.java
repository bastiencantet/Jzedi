package com.intellij.execution.runners;

import com.intellij.execution.DefaultExecutionTarget;
import com.intellij.execution.ExecutionException;
import com.intellij.execution.ExecutionTarget;
import com.intellij.execution.Executor;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.configurations.ConfigurationPerRunnerSettings;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.configurations.RunnerSettings;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

public final class ExecutionEnvironment extends UserDataHolderBase implements Disposable {
    private static final AtomicLong IDS = new AtomicLong();
    private final Executor executor;
    private final ProgramRunner<?> runner;
    private final RunnerAndConfigurationSettings settings;
    private final Project project;
    private final RunProfile profile;
    private final ExecutionTarget target;
    private final RunnerSettings runnerSettings;
    private final ConfigurationPerRunnerSettings configurationSettings;
    private final String modulePath;
    private long executionId = getNextUnusedExecutionId();
    private RunContentDescriptor reuse;
    private ProgramRunner.Callback callback;
    private DataContext dataContext = DataContext.EMPTY_CONTEXT;
    private boolean headless;
    private boolean currentFile;
    private boolean automatic;

    public ExecutionEnvironment() {
        this(null, null, null, null, null, DefaultExecutionTarget.INSTANCE, null, null, null);
    }

    public ExecutionEnvironment(Executor executor, ProgramRunner<?> runner, RunnerAndConfigurationSettings settings, Project project) {
        this(executor, runner, settings, project, settings == null ? null : settings.getConfiguration(),
                DefaultExecutionTarget.INSTANCE, null, null, null);
    }

    ExecutionEnvironment(Executor executor, ProgramRunner<?> runner, RunnerAndConfigurationSettings settings, Project project,
            RunProfile profile, ExecutionTarget target, RunnerSettings runnerSettings,
            ConfigurationPerRunnerSettings configurationSettings, String modulePath) {
        this.executor = executor;
        this.runner = runner;
        this.settings = settings;
        this.project = project;
        this.profile = profile;
        this.target = target;
        this.runnerSettings = runnerSettings;
        this.configurationSettings = configurationSettings;
        this.modulePath = modulePath;
    }

    public Project getProject() { return project; }
    public Executor getExecutor() { return executor; }
    public ProgramRunner<?> getRunner() { return runner; }
    public RunnerAndConfigurationSettings getRunnerAndConfigurationSettings() { return settings; }
    public RunProfile getRunProfile() { return profile; }
    public RunProfileState getState() throws ExecutionException {
        if (profile == null) throw new ExecutionException("No run profile was configured");
        if (project == null || project.isDisposed()) throw new ExecutionException("The execution project is closed");
        return profile.getState(executor, this);
    }
    public long getExecutionId() { return executionId; }
    public void setExecutionId(long value) { executionId = value; }
    public long assignNewExecutionId() { return executionId = getNextUnusedExecutionId(); }
    public static long getNextUnusedExecutionId() { return IDS.incrementAndGet(); }
    public ExecutionTarget getExecutionTarget() { return target; }
    public RunnerSettings getRunnerSettings() { return runnerSettings; }
    public ConfigurationPerRunnerSettings getConfigurationSettings() { return configurationSettings; }
    public RunContentDescriptor getContentToReuse() { return reuse != null && !reuse.isDisposed() ? reuse : null; }
    public void setContentToReuse(RunContentDescriptor value) { reuse = value; }
    public ProgramRunner.Callback getCallback() { return callback; }
    public void setCallback(ProgramRunner.Callback value) { callback = value; }
    public DataContext getDataContext() { return dataContext; }
    public void setDataContext(DataContext value) { dataContext = Objects.requireNonNullElse(value, DataContext.EMPTY_CONTEXT); }
    public String getModulePath() { return modulePath; }
    public boolean isHeadless() { return headless; }
    public void setHeadless() { headless = true; }
    public boolean isRunningCurrentFile() { return currentFile; }
    public void setRunningCurrentFile(boolean value) { currentFile = value; }
    public boolean isAutoTriggered() { return automatic; }
    public void setAutoTriggered(boolean value) { automatic = value; }

    @Override public void dispose() {
        reuse = null;
        callback = null;
        dataContext = DataContext.EMPTY_CONTEXT;
        clearUserData();
    }

    @Override public String toString() { return profile == null ? "Unconfigured execution" : profile.getName(); }
}

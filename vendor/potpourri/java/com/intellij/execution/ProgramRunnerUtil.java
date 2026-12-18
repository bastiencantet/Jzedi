package com.intellij.execution;

import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.impl.ExecutionManagerImpl;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.ExecutionEnvironmentBuilder;
import com.intellij.execution.runners.ProgramRunner;
import com.intellij.execution.runners.StateProgramRunner;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import javax.swing.Icon;

public final class ProgramRunnerUtil {
    private ProgramRunnerUtil() {}

    public static ProgramRunner<?> getRunner(String executor, RunnerAndConfigurationSettings settings) {
        return ProgramRunner.getRunner(executor, settings.getConfiguration());
    }

    public static void executeConfiguration(RunnerAndConfigurationSettings settings, Executor executor) {
        executeConfiguration(settings.getConfiguration().getProject(), settings, executor);
    }
    public static void executeConfiguration(Project project, RunnerAndConfigurationSettings settings, Executor executor) {
        if (settings.getConfiguration().getProject() != project)
            throw new IllegalArgumentException("The run configuration belongs to a different project");
        if (!executor.isApplicable(project)) throw new IllegalStateException("The executor is unavailable");
        var builder = ExecutionEnvironmentBuilder.createOrNull(executor, settings);
        if (builder == null) throw new IllegalStateException("No runner for " + executor.getId());
        executeConfigurationAsync(builder.build(), false, false, null);
    }
    public static void executeConfiguration(ExecutionEnvironment environment, boolean showSettings, boolean assignNewId) {
        var manager = ExecutionManagerImpl.getInstance(environment.getProject());
        if (environment.getRunner() instanceof StateProgramRunner) {
            manager.executeConfiguration(environment, showSettings, assignNewId);
        } else {
            // Third-party runners may not go through ExecutionManager themselves.
            manager.compileAndRun(() -> manager.executeConfiguration(environment, showSettings, assignNewId),
                    environment, () -> handleExecutionError(environment.getProject(), environment,
                    new ExecutionException("Execution preparation failed"), environment.getRunProfile()));
        }
    }
    public static void executeConfigurationAsync(ExecutionEnvironment environment, boolean showSettings, boolean assignNewId,
            ProgramRunner.Callback callback) {
        if (callback != null) environment.setCallback(callback);
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            if (!environment.getProject().isDisposed()) executeConfiguration(environment, showSettings, assignNewId);
        });
    }
    public static void handleExecutionError(Project project, ExecutionEnvironment environment, Throwable failure, RunProfile profile) {
        if (project.isDisposed()) return;
        var callback = environment.getCallback();
        if (callback != null) callback.processNotStarted(failure);
        Logger.getInstance(ProgramRunnerUtil.class).error("Run configuration " + profile.getName() + ": " + failure.getMessage(), failure);
    }
    public static String getCannotRunOnErrorMessage(RunProfile profile, ExecutionTarget target) {
        return profile.getName() + " cannot run on " + target.getDisplayName();
    }
    public static Icon getRawIcon(RunnerAndConfigurationSettings settings) { return settings.getConfiguration().getIcon(); }
    public static Icon getConfigurationIcon(RunnerAndConfigurationSettings settings, boolean invalid) {
        var icon = getRawIcon(settings);
        return invalid && icon instanceof javax.swing.ImageIcon image
                ? new javax.swing.ImageIcon(javax.swing.GrayFilter.createDisabledImage(image.getImage())) : icon;
    }
    public static String shortenName(String name, int maximum) {
        if (maximum < 0) throw new IllegalArgumentException("Negative name length");
        if (name.length() <= maximum) return name;
        if (maximum <= 3) return name.substring(0, maximum);
        return name.substring(0, maximum - 3) + "...";
    }
}

package com.intellij.execution.runners;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunnerSettings;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.remoteServer.impl.runtime.DeployToServerRunner;

public interface ProgramRunner<T extends RunnerSettings> {
    ExtensionPointName<ProgramRunner<?>> PROGRAM_RUNNER_EP = new ExtensionPointName<>("com.intellij.programRunner");

    static ProgramRunner<?> findRunnerById(String id) {
        var declared = PROGRAM_RUNNER_EP.findFirstSafe(candidate -> id.equals(candidate.getRunnerId()));
        return declared == null && DeployToServerRunner.RUNNER_ID.equals(id)
            ? DeployToServerRunner.INSTANCE : declared;
    }

    @SuppressWarnings("unchecked")
    static ProgramRunner<RunnerSettings> getRunner(String executorId, RunProfile profile) {
        var runner = PROGRAM_RUNNER_EP.findFirstSafe(candidate -> candidate.canRun(executorId, profile));
        if (runner == null && DeployToServerRunner.INSTANCE.canRun(executorId, profile)) runner = DeployToServerRunner.INSTANCE;
        if (runner == null && StateProgramRunner.INSTANCE.canRun(executorId, profile)) runner = StateProgramRunner.INSTANCE;
        return (ProgramRunner<RunnerSettings>)runner;
    }

    @FunctionalInterface
    interface Callback {
        void processStarted(com.intellij.execution.ui.RunContentDescriptor descriptor);
        default void processNotStarted() {}
        default void processNotStarted(Throwable failure) { processNotStarted(); }
    }

    String getRunnerId();
    boolean canRun(String executorId, RunProfile profile);
    void execute(ExecutionEnvironment environment) throws ExecutionException;
    default void execute(ExecutionEnvironment environment, Callback callback) throws ExecutionException {
        environment.setCallback(callback);
        execute(environment);
    }
    default void checkConfiguration(RunnerSettings settings, com.intellij.execution.configurations.ConfigurationPerRunnerSettings configuration)
            throws com.intellij.execution.configurations.RuntimeConfigurationException {}
    default void onProcessStarted(RunnerSettings settings, com.intellij.execution.ExecutionResult result) {}
    default String getStartActionText(com.intellij.execution.Executor executor, com.intellij.execution.configurations.RunConfiguration configuration) {
        return executor.getStartActionText(configuration.getName());
    }
    default com.intellij.openapi.options.SettingsEditor<T> getSettingsEditor(com.intellij.execution.Executor executor,
            com.intellij.execution.configurations.RunConfiguration configuration) { return null; }
}

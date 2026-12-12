package com.intellij.execution;

import com.intellij.execution.configurations.RuntimeConfigurationException;
import com.intellij.execution.configurations.RuntimeConfigurationWarning;
import com.intellij.execution.executors.DefaultRunExecutor;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.ProgramRunner;
import com.intellij.execution.runners.StateProgramRunner;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;

public final class ProgramRunnerUtil {
    private ProgramRunnerUtil() {}

    public static void executeConfiguration(RunnerAndConfigurationSettings settings, Executor executor) {
        var configuration = settings.getConfiguration();
        var project = configuration.getProject();
        if (!executor.isApplicable(project)) throw new IllegalStateException("The executor is unavailable");
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                if (project.isDisposed()) return;
                try {
                    configuration.checkConfiguration();
                } catch (RuntimeConfigurationWarning warning) {
                    Logger.getInstance(ProgramRunnerUtil.class).warn(warning);
                }
                var runner = ProgramRunner.PROGRAM_RUNNER_EP.findFirstSafe(
                    candidate -> candidate.canRun(executor.getId(), configuration));
                if (runner == null && DefaultRunExecutor.EXECUTOR_ID.equals(executor.getId())) {
                    runner = StateProgramRunner.INSTANCE;
                }
                if (runner == null) throw new ExecutionException("No runner for " + executor.getId());
                runner.execute(new ExecutionEnvironment(executor, runner, settings, project));
            } catch (ExecutionException | RuntimeConfigurationException failure) {
                Logger.getInstance(ProgramRunnerUtil.class).error(
                    "Run configuration " + settings.getName() + ": " + failure.getMessage(), failure);
            }
        });
    }
}

package com.intellij.execution.runners;

import com.intellij.execution.ExecutionManager;
import com.intellij.execution.Executor;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.execution.impl.ExecutionManagerImpl;
import com.intellij.execution.ui.RunContentDescriptor;

public final class ExecutionUtil {
    private ExecutionUtil() {}

    public static void restart(ExecutionEnvironment environment) {
        ExecutionManager.getInstance(environment.getProject()).restartRunProfile(environment);
    }
    public static void runConfiguration(RunnerAndConfigurationSettings settings, Executor executor) {
        com.intellij.execution.ProgramRunnerUtil.executeConfiguration(settings, executor);
    }
    public static void stopProcess(RunContentDescriptor descriptor) { ExecutionManagerImpl.stopProcess(descriptor); }
}

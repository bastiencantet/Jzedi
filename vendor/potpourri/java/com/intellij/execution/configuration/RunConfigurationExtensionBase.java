package com.intellij.execution.configuration;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.Location;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.configurations.RunConfigurationBase;
import com.intellij.execution.configurations.RunnerSettings;

public abstract class RunConfigurationExtensionBase<T extends RunConfigurationBase<?>> {
    public abstract boolean isApplicableFor(T configuration);
    public abstract boolean isEnabledFor(T configuration, RunnerSettings runnerSettings);
    protected abstract void patchCommandLine(T configuration, RunnerSettings runnerSettings,
            GeneralCommandLine command, String runnerId) throws ExecutionException;
    protected void extendCreatedConfiguration(T configuration, Location<?> location) {}
}

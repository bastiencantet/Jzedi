package com.intellij.execution.impl;

import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.openapi.extensions.ExtensionPointName;

public interface RunConfigurationBeforeRunProviderDelegate {
    ExtensionPointName<RunConfigurationBeforeRunProviderDelegate> EP_NAME =
        new ExtensionPointName<>("com.intellij.runConfigurationBeforeRunProviderDelegate");

    void beforeRun(ExecutionEnvironment environment);
}

package com.intellij.execution;

import com.intellij.execution.configurations.ConfigurationFactory;
import com.intellij.execution.configurations.ConfigurationType;
import com.intellij.execution.configurations.RunConfiguration;

public interface RunnerAndConfigurationSettings {
    RunConfiguration getConfiguration();
    default ConfigurationFactory getFactory() { return getConfiguration().getFactory(); }
    default ConfigurationType getType() { return getConfiguration().getType(); }
    default String getName() { return getConfiguration().getName(); }
    default void setName(String name) { getConfiguration().setName(name); }
    boolean isTemplate();
    boolean isTemporary();
    void setTemporary(boolean temporary);
    default String getUniqueID() { return getType().getId() + "." + getName(); }
}

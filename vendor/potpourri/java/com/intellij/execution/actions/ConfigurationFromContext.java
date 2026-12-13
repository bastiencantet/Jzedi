package com.intellij.execution.actions;

import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.configurations.ConfigurationType;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.psi.PsiElement;

public abstract class ConfigurationFromContext {
    public abstract RunnerAndConfigurationSettings getConfigurationSettings();
    public abstract void setConfigurationSettings(RunnerAndConfigurationSettings settings);
    public abstract PsiElement getSourceElement();

    public RunConfiguration getConfiguration() { return getConfigurationSettings().getConfiguration(); }
    public ConfigurationType getConfigurationType() { return getConfiguration().getType(); }

    public boolean isPreferredTo(ConfigurationFromContext other) { return true; }
    public boolean shouldReplace(ConfigurationFromContext other) { return false; }
    public boolean isProducedBy(Class<? extends RunConfigurationProducer> type) { return false; }
}

package com.intellij.execution.actions;

import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.psi.PsiElement;
import java.util.Objects;

public class ConfigurationFromContextImpl extends ConfigurationFromContext {
    private final RunConfigurationProducer<?> producer;
    private RunnerAndConfigurationSettings settings;
    private final PsiElement source;

    public ConfigurationFromContextImpl(RunConfigurationProducer<?> producer,
                                        RunnerAndConfigurationSettings settings, PsiElement source) {
        this.producer = Objects.requireNonNull(producer);
        this.settings = Objects.requireNonNull(settings);
        this.source = Objects.requireNonNull(source);
    }

    @Override public RunnerAndConfigurationSettings getConfigurationSettings() { return settings; }

    @Override public void setConfigurationSettings(RunnerAndConfigurationSettings replacement) {
        var current = settings.getConfiguration();
        var next = replacement.getConfiguration();
        if (next.getProject() != current.getProject() || replacement.getType() != settings.getType()) {
            throw new IllegalArgumentException("The replacement belongs to a different project or configuration type");
        }
        settings = replacement;
    }

    @Override public PsiElement getSourceElement() { return source; }

    @Override public boolean isPreferredTo(ConfigurationFromContext other) {
        return producer.isPreferredConfiguration(this, other);
    }

    @Override public boolean shouldReplace(ConfigurationFromContext other) {
        return producer.shouldReplace(this, other);
    }

    @Override public boolean isProducedBy(Class<? extends RunConfigurationProducer> type) {
        return type.isInstance(producer);
    }
}

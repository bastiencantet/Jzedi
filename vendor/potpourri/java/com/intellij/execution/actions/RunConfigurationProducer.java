package com.intellij.execution.actions;

import com.intellij.execution.RunManager;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.configurations.ConfigurationFactory;
import com.intellij.execution.configurations.ConfigurationType;
import com.intellij.execution.configurations.ConfigurationTypeUtil;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.openapi.util.Ref;
import com.intellij.psi.PsiElement;
import java.util.List;
import java.util.Objects;

public abstract class RunConfigurationProducer<T extends RunConfiguration> implements PossiblyDumbAware {
    public static final ExtensionPointName<RunConfigurationProducer> EP_NAME =
        new ExtensionPointName<>("com.intellij.runConfigurationProducer", RunConfigurationProducer.class);

    private final ConfigurationFactory factory;

    protected RunConfigurationProducer(ConfigurationFactory factory) { this.factory = Objects.requireNonNull(factory); }

    protected RunConfigurationProducer(Class<? extends ConfigurationType> type) {
        this(ConfigurationTypeUtil.findConfigurationType(type));
    }

    protected RunConfigurationProducer(ConfigurationType type) { this(type.getConfigurationFactories()[0]); }

    public RunConfigurationProducer(boolean lazy) { factory = null; }

    public ConfigurationFactory getConfigurationFactory() {
        if (factory == null) throw new IllegalStateException("A lazy producer must supply its factory");
        return factory;
    }

    public final ConfigurationType getConfigurationType() {
        return Objects.requireNonNull(getConfigurationFactory().getType());
    }

    @SuppressWarnings("unchecked")
    public ConfigurationFromContext createConfigurationFromContext(ConfigurationContext context) {
        Objects.requireNonNull(context);
        var project = context.getProject();
        PsiElement element = context.getPsiLocation();
        if (project == null || project.isDisposed()
                || (element != null && (!element.isValid() || element.getProject() != project))) return null;

        var settings = cloneTemplateConfiguration(context);
        var source = Ref.create(element);
        try {
            if (!setupConfigurationFromContext((T) settings.getConfiguration(), context, source)) return null;
        } catch (ProcessCanceledException cancelled) {
            throw cancelled;
        } catch (IndexNotReadyException unavailable) {
            return null;
        } catch (RuntimeException | LinkageError failure) {
            Logger.getInstance(RunConfigurationProducer.class).error(failure);
            return null;
        }
        var selected = source.get();
        if (selected == null || !selected.isValid() || selected.getProject() != project
                || project.isDisposed()) return null;
        return new ConfigurationFromContextImpl(this, settings, selected);
    }

    protected abstract boolean setupConfigurationFromContext(T configuration, ConfigurationContext context,
                                                              Ref<PsiElement> source);

    public abstract boolean isConfigurationFromContext(T configuration, ConfigurationContext context);

    public boolean isPreferredConfiguration(ConfigurationFromContext self, ConfigurationFromContext other) {
        return true;
    }

    public boolean shouldReplace(ConfigurationFromContext self, ConfigurationFromContext other) {
        return false;
    }

    public ConfigurationFromContext findOrCreateConfigurationFromContext(ConfigurationContext context) {
        if (context.getLocation() == null) return null;
        var result = createConfigurationFromContext(context);
        if (result == null) return null;
        var existing = findExistingConfiguration(context);
        if (existing != null) {
            result.setConfigurationSettings(existing);
        } else {
            var configuration = result.getConfiguration();
            configuration.setName(context.getRunManager().suggestUniqueName(
                configuration.getName(), configuration.getType()));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    public RunnerAndConfigurationSettings findExistingConfiguration(ConfigurationContext context) {
        var project = context.getProject();
        if (project == null || project.isDisposed()) return null;
        for (var settings : getConfigurationSettingsList(context.getRunManager())) {
            ProgressManager.checkCanceled();
            if (isConfigurationFromContext((T) settings.getConfiguration(), context)) return settings;
        }
        return null;
    }

    protected List<RunnerAndConfigurationSettings> getConfigurationSettingsList(RunManager manager) {
        var type = getConfigurationType();
        return manager.getAllSettings().stream().filter(settings -> settings.getType() == type).toList();
    }

    protected RunnerAndConfigurationSettings cloneTemplateConfiguration(ConfigurationContext context) {
        return cloneTemplateConfigurationStatic(context, getConfigurationFactory());
    }

    protected static RunnerAndConfigurationSettings cloneTemplateConfigurationStatic(
            ConfigurationContext context, ConfigurationFactory factory) {
        var manager = context.getRunManager();
        var original = context.getOriginalConfiguration(factory.getType());
        if (original != null && original.getFactory() == factory) {
            return manager.createConfiguration(original.clone(), factory);
        }
        return manager.createConfiguration("", factory);
    }

    public static <P extends RunConfigurationProducer> P getInstance(Class<? extends P> type) {
        var producer = EP_NAME.findExtension(type);
        assert producer != null : type;
        if (producer == null) throw new IllegalStateException("Unknown configuration producer " + type.getName());
        return producer;
    }
}

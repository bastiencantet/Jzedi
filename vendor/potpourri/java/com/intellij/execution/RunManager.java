package com.intellij.execution;

import com.intellij.execution.configurations.ConfigurationFactory;
import com.intellij.execution.configurations.ConfigurationType;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.execution.configurations.RunConfigurationBase;
import com.intellij.openapi.project.Project;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class RunManager {
    public static final Companion Companion = new Companion();
    public static final class Companion {
        public RunManager getInstance(Project project) { return RunManager.getInstance(project); }
    }

    private final Project project;
    private final List<RunnerAndConfigurationSettings> configurations = new ArrayList<>();
    private final Map<ConfigurationFactory, RunnerAndConfigurationSettings> templates = new HashMap<>();
    private RunnerAndConfigurationSettings selected;

    public RunManager(Project project) { this.project = project; }
    public static RunManager getInstance(Project project) { return project.getService(RunManager.class); }
    public synchronized List<RunnerAndConfigurationSettings> getAllSettings() { return List.copyOf(configurations); }
    public synchronized RunnerAndConfigurationSettings getSelectedConfiguration() { return selected; }
    public synchronized void setSelectedConfiguration(RunnerAndConfigurationSettings settings) { selected = settings; }

    public synchronized void addConfiguration(RunnerAndConfigurationSettings settings) {
        if (!settings.isTemplate() && !configurations.contains(settings)) configurations.add(settings);
    }

    public synchronized RunnerAndConfigurationSettings getConfigurationTemplate(ConfigurationFactory factory) {
        return templates.computeIfAbsent(factory, current -> {
            var template = current.createTemplateConfiguration(project, this);
            requireOwnedConfiguration(template, current);
            var settings = new Settings(template, true);
            current.configureDefaultSettings(settings);
            return settings;
        });
    }

    public RunnerAndConfigurationSettings createConfiguration(String name, ConfigurationFactory factory) {
        var configuration = factory.createConfiguration(name, getConfigurationTemplate(factory).getConfiguration());
        var settings = createConfiguration(configuration, factory);
        if (configuration instanceof RunConfigurationBase<?> base) base.onNewConfigurationCreated();
        return settings;
    }

    public RunnerAndConfigurationSettings createConfiguration(
            RunConfiguration configuration, ConfigurationFactory factory) {
        requireOwnedConfiguration(configuration, factory);
        return new Settings(configuration, false);
    }

    private void requireOwnedConfiguration(RunConfiguration configuration, ConfigurationFactory factory) {
        if (configuration.getProject() != project || configuration.getFactory() != factory
                || configuration.getType() != factory.getType()) {
            throw new IllegalArgumentException("The run configuration belongs to a different project, factory or type");
        }
    }

    public String suggestUniqueName(String name, ConfigurationType type) {
        return suggestUniqueName(name, getAllSettings().stream().filter(settings -> settings.getType().equals(type))
            .map(RunnerAndConfigurationSettings::getName).toList());
    }

    public static String suggestUniqueName(String name, java.util.Collection<String> existing) {
        if (!existing.contains(name)) return name;
        for (int suffix = 2; ; suffix++) {
            String candidate = name + " (" + suffix + ")";
            if (!existing.contains(candidate)) return candidate;
        }
    }

    private static final class Settings implements RunnerAndConfigurationSettings {
        private final RunConfiguration configuration;
        private final boolean template;
        private boolean temporary;

        Settings(RunConfiguration configuration, boolean template) {
            this.configuration = configuration;
            this.template = template;
        }

        @Override public RunConfiguration getConfiguration() { return configuration; }
        @Override public boolean isTemplate() { return template; }
        @Override public boolean isTemporary() { return temporary; }
        @Override public void setTemporary(boolean value) { temporary = value; }
    }
}

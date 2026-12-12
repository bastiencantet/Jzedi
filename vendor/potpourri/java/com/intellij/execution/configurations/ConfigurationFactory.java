package com.intellij.execution.configurations;

import com.intellij.execution.RunManager;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.openapi.project.Project;
import javax.swing.Icon;

public abstract class ConfigurationFactory {
    public static final ConfigurationFactory[] EMPTY_ARRAY = {};
    private final ConfigurationType type;

    protected ConfigurationFactory(ConfigurationType type) { this.type = type; }
    protected ConfigurationFactory() { this(null); }

    public RunConfiguration createConfiguration(String name, RunConfiguration template) {
        var configuration = template.clone();
        configuration.setName(name);
        return configuration;
    }

    public abstract RunConfiguration createTemplateConfiguration(Project project);
    public RunConfiguration createTemplateConfiguration(Project project, RunManager manager) {
        return createTemplateConfiguration(project);
    }

    public ConfigurationType getType() { return type; }
    public String getId() { return getName(); }
    public String getName() { return getType().getDisplayName(); }
    public boolean isApplicable(Project project) { return true; }
    public boolean isEditableInDumbMode() { return getType().isDumbAware(); }
    public Icon getIcon() { return type == null ? null : type.getIcon(); }
    public Icon getIcon(RunConfiguration configuration) { return getIcon(); }
    public void configureDefaultSettings(RunnerAndConfigurationSettings settings) {}
}

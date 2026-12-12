package com.intellij.execution.configurations;

import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;

public abstract class ConfigurationTypeBase implements ConfigurationType {
    private final String id;
    private final String displayName;
    private final String description;
    private final Icon icon;
    private final List<ConfigurationFactory> factories = new ArrayList<>();

    public ConfigurationTypeBase(String id, String displayName, String description, Icon icon) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
        this.icon = icon;
    }

    protected final void addFactory(ConfigurationFactory factory) { factories.add(factory); }
    @Override public final String getId() { return id; }
    @Override public String getDisplayName() { return displayName; }
    @Override public final String getConfigurationTypeDescription() { return description; }
    @Override public Icon getIcon() { return icon; }
    @Override public ConfigurationFactory[] getConfigurationFactories() {
        return factories.toArray(ConfigurationFactory[]::new);
    }
}

package com.intellij.execution.configurations;

import com.intellij.openapi.util.NotNullLazyValue;
import java.util.Objects;
import javax.swing.Icon;
import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class SimpleConfigurationType extends ConfigurationFactory implements ConfigurationType {
    private final String id;
    private final String name;
    private final String description;
    private final NotNullLazyValue<Icon> icon;

    protected SimpleConfigurationType(String id, String name, String description, NotNullLazyValue<Icon> icon) {
        this.id = Objects.requireNonNull(id);
        this.name = Objects.requireNonNull(name);
        this.description = description;
        this.icon = Objects.requireNonNull(icon);
    }

    public SimpleConfigurationType(String id, String name, String description, NotNullLazyValue<Icon> icon,
                                   int mask, DefaultConstructorMarker marker) {
        this(id, name, (mask & 4) != 0 ? null : description, icon);
    }

    @Override public final String getId() { return id; }
    @Override public final String getDisplayName() { return name; }
    @Override public final String getName() { return name; }
    @Override public final String getConfigurationTypeDescription() {
        return description == null || description.isEmpty() ? name : description;
    }
    @Override public final Icon getIcon() { return icon.getValue(); }
    @Override public final Icon getIcon(RunConfiguration configuration) { return getIcon(); }
    @Override public final ConfigurationFactory[] getConfigurationFactories() { return new ConfigurationFactory[]{this}; }
    @Override public final SimpleConfigurationType getType() { return this; }
}

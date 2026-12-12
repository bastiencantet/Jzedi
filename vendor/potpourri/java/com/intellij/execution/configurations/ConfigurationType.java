package com.intellij.execution.configurations;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.PossiblyDumbAware;
import javax.swing.Icon;

public interface ConfigurationType extends PossiblyDumbAware {
    ExtensionPointName<ConfigurationType> CONFIGURATION_TYPE_EP =
        new ExtensionPointName<>("com.intellij.configurationType", ConfigurationType.class);

    String getId();
    String getDisplayName();
    String getConfigurationTypeDescription();
    Icon getIcon();
    ConfigurationFactory[] getConfigurationFactories();
    default String getTag() { return null; }
    default String getHelpTopic() { return null; }
    default boolean isManaged() { return true; }
}

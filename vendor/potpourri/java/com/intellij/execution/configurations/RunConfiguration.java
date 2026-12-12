package com.intellij.execution.configurations;

import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.options.SettingsEditor;
import com.intellij.openapi.project.Project;
import org.jdom.Element;

public interface RunConfiguration extends RunProfile, Cloneable {
    DataKey<RunConfiguration> DATA_KEY = DataKey.create("runConfiguration");
    ConfigurationFactory getFactory();
    default ConfigurationType getType() { return getFactory().getType(); }
    Project getProject();
    void setName(String name);
    SettingsEditor<? extends RunConfiguration> getConfigurationEditor();
    RunConfiguration clone();
    default void checkConfiguration() throws RuntimeConfigurationException {}
    default void readExternal(Element element) throws com.intellij.openapi.util.InvalidDataException {}
    default void writeExternal(Element element) {}
}

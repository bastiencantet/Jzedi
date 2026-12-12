package com.intellij.remoteServer.configuration.deployment;

import com.intellij.openapi.options.SettingsEditor;
import com.intellij.remoteServer.configuration.RemoteServer;
import com.intellij.remoteServer.configuration.ServerConfiguration;
import java.util.List;

public abstract class DeploymentConfigurator<D extends DeploymentConfiguration, S extends ServerConfiguration> {
    public abstract List<DeploymentSource> getAvailableDeploymentSources();
    public abstract D createDefaultConfiguration(DeploymentSource source);
    public abstract SettingsEditor<D> createEditor(DeploymentSource source, RemoteServer<S> server);

    public boolean isGeneratedConfigurationName(String name, DeploymentSource source, D configuration) {
        return java.util.Objects.equals(name, suggestConfigurationName(source, configuration));
    }

    public String suggestConfigurationName(DeploymentSource source, D configuration) {
        return source.getPresentableName();
    }
}

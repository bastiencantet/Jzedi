package com.intellij.remoteServer;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.remoteServer.configuration.ServerConfiguration;
import com.intellij.remoteServer.configuration.deployment.DeploymentConfigurator;
import com.intellij.remoteServer.configuration.deployment.SingletonDeploymentSourceType;
import com.intellij.openapi.project.Project;
import java.util.List;
import javax.swing.Icon;

public abstract class ServerType<C extends ServerConfiguration> {
    public static final ExtensionPointName<ServerType<?>> EP_NAME = new ExtensionPointName<>("com.intellij.remoteServer.type");
    private final String id;
    protected ServerType(String id) { this.id = id; }
    public String getId() { return id; }
    public abstract String getPresentableName();
    public abstract C createDefaultConfiguration();
    public String getDeploymentConfigurationTypePresentableName() { return getPresentableName(); }
    public String getDeploymentConfigurationFactoryId() { return getId(); }
    public Icon getIcon() { return null; }
    public boolean mayHaveProjectSpecificDeploymentSources() { return false; }
    public List<SingletonDeploymentSourceType> getSingletonDeploymentSourceTypes() { return List.of(); }
    public DeploymentConfigurator<?, C> createDeploymentConfigurator(Project project) {
        throw new UnsupportedOperationException("No deployment configurator for " + getId());
    }
}

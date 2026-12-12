package com.intellij.remoteServer.impl.configuration.deployment;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.Executor;
import com.intellij.execution.configurations.ConfigurationFactory;
import com.intellij.execution.configurations.LocatableConfiguration;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.execution.configurations.RunConfigurationBase;
import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.configurations.RuntimeConfigurationError;
import com.intellij.execution.configurations.RuntimeConfigurationException;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SettingsEditor;
import com.intellij.openapi.project.Project;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.RemoteServer;
import com.intellij.remoteServer.configuration.RemoteServersManager;
import com.intellij.remoteServer.configuration.ServerConfiguration;
import com.intellij.remoteServer.configuration.deployment.DeploymentConfiguration;
import com.intellij.remoteServer.configuration.deployment.DeploymentConfigurator;
import com.intellij.remoteServer.configuration.deployment.DeploymentSource;
import javax.swing.JComponent;
import org.jdom.Element;

public class DeployToServerRunConfiguration<S extends ServerConfiguration, D extends DeploymentConfiguration>
        extends RunConfigurationBase<Element> implements LocatableConfiguration {
    private final ServerType<S> serverType;
    private final DeploymentConfigurator<D, S> configurator;
    private String serverName;
    private DeploymentSource source;
    private D configuration;

    public DeployToServerRunConfiguration(Project project, ConfigurationFactory factory, String name,
            ServerType<S> serverType, DeploymentConfigurator<D, S> configurator) {
        super(project, factory, name);
        this.serverType = serverType;
        this.configurator = configurator;
    }

    public ServerType<S> getServerType() { return serverType; }
    public String getServerName() { return serverName; }
    public void setServerName(String name) { serverName = name; }
    public DeploymentSource getDeploymentSource() { return source; }
    public void setDeploymentSource(DeploymentSource source) {
        this.source = source;
        this.configuration = source == null ? null : configurator.createDefaultConfiguration(source);
    }
    public D getDeploymentConfiguration() { return configuration; }
    public void setDeploymentConfiguration(D configuration) { this.configuration = configuration; }

    private RemoteServer<S> findServer() {
        var available = RemoteServersManager.getInstance().getServers(serverType);
        return available.stream().filter(server -> server.getConfiguration().isVisibleInProject(getProject()))
            .filter(server -> java.util.Objects.equals(server.getName(), serverName)).findFirst().orElse(null);
    }

    @Override public String suggestedName() {
        return source == null ? null : configurator.suggestConfigurationName(source, configuration);
    }

    @Override public boolean isGeneratedName() {
        return source != null && configurator.isGeneratedConfigurationName(getName(), source, configuration);
    }

    @Override public void checkConfiguration() throws RuntimeConfigurationException {
        var server = findServer();
        if (server == null) throw new RuntimeConfigurationError("Deployment server is unavailable: " + serverName);
        if (source == null || !source.isValid() || configuration == null) {
            throw new RuntimeConfigurationError("Deployment source is unavailable");
        }
        configuration.checkConfiguration(server, source, getProject());
    }

    @Override public RunProfileState getState(Executor executor, ExecutionEnvironment environment)
            throws ExecutionException {
        var server = findServer();
        if (server == null || source == null || configuration == null) {
            throw new ExecutionException("The deployment is missing a server, source or configuration");
        }
        var state = DeployToServerStateProvider.getFirstNotNullState(server, executor, environment, source, configuration);
        if (state == null) throw new ExecutionException("No run state registered for " + serverType.getPresentableName());
        return state;
    }

    @Override public SettingsEditor<DeployToServerRunConfiguration<S, D>> getConfigurationEditor() {
        var editor = configurator.createEditor(source, findServer());
        return new SettingsEditor<>() {
            @Override protected JComponent createEditor() { return editor.getComponent(); }
            @Override protected void resetEditorFrom(DeployToServerRunConfiguration<S, D> settings) {
                editor.resetFrom(settings.configuration);
            }
            @Override protected void applyEditorTo(DeployToServerRunConfiguration<S, D> settings)
                    throws ConfigurationException {
                editor.applyTo(settings.configuration);
            }
            @Override protected void disposeEditor() { editor.dispose(); }
        };
    }

    @Override public RunConfiguration clone() {
        @SuppressWarnings("unchecked")
        var copy = (DeployToServerRunConfiguration<S, D>) super.clone();
        if (configuration != null) {
            copy.configuration = configurator.createDefaultConfiguration(source);
            copyState(copy.configuration.getSerializer(), configuration.getSerializer());
        }
        return copy;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void copyState(com.intellij.openapi.components.PersistentStateComponent target,
            com.intellij.openapi.components.PersistentStateComponent<?> source) {
        var state = source.getState();
        if (state != null) target.loadState(state instanceof Element element ? element.clone() : state);
    }
}

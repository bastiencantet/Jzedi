package com.intellij.remoteServer.impl.configuration.deployment;

import com.intellij.execution.configurations.ConfigurationFactory;
import com.intellij.execution.configurations.ConfigurationTypeBase;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.openapi.project.Project;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.ServerConfiguration;
import com.intellij.remoteServer.configuration.deployment.DeploymentSourceType;
import com.intellij.remoteServer.configuration.deployment.SingletonDeploymentSourceType;
import java.util.HashMap;
import java.util.Map;

public final class DeployToServerConfigurationType<S extends ServerConfiguration> extends ConfigurationTypeBase {
    private final ServerType<S> serverType;
    private final Map<String, ConfigurationFactory> singletonFactories = new HashMap<>();
    private final ConfigurationFactory projectFactory;

    public DeployToServerConfigurationType(ServerType<S> serverType) {
        super(serverType.getId() + "-deploy", serverType.getDeploymentConfigurationTypePresentableName(),
            "Deploy to " + serverType.getPresentableName(), serverType.getIcon());
        this.serverType = serverType;
        projectFactory = serverType.mayHaveProjectSpecificDeploymentSources() ? factory(serverType, null) : null;
        if (projectFactory != null) addFactory(projectFactory);
        for (var source : serverType.getSingletonDeploymentSourceTypes()) {
            var factory = factory(serverType, source);
            singletonFactories.put(source.getId(), factory);
            addFactory(factory);
        }
    }

    private ConfigurationFactory factory(ServerType<S> serverType, SingletonDeploymentSourceType singleton) {
        return new ConfigurationFactory(this) {
            @Override public String getName() {
                return singleton == null ? serverType.getPresentableName() : singleton.getPresentableName();
            }

            @Override public String getId() {
                return singleton == null ? serverType.getDeploymentConfigurationFactoryId() : singleton.getId();
            }

            @Override public RunConfiguration createTemplateConfiguration(Project project) {
                var configuration = new DeployToServerRunConfiguration<>(project, this, getName(),
                    serverType, serverType.createDeploymentConfigurator(project));
                if (singleton != null) configuration.setDeploymentSource(singleton.getSingletonSource());
                return configuration;
            }
        };
    }

    public ConfigurationFactory getFactoryForType(DeploymentSourceType<?> source) {
        if (source instanceof SingletonDeploymentSourceType singleton
                && serverType.getSingletonDeploymentSourceTypes().contains(singleton)) {
            var factory = singletonFactories.get(singleton.getId());
            if (factory != null) return factory;
        }
        if (projectFactory != null) return projectFactory;
        throw new IllegalArgumentException("Unregistered deployment source: " + source.getId());
    }
}

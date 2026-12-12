package com.intellij.remoteServer.impl.configuration.deployment;

import com.intellij.execution.configurations.ConfigurationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.remoteServer.ServerType;
import com.intellij.remoteServer.configuration.ServerConfiguration;
import java.util.IdentityHashMap;
import java.util.Map;

public final class DeployToServerConfigurationTypesRegistrar {
    private final Map<ServerType<?>, DeployToServerConfigurationType<?>> types = new IdentityHashMap<>();

    public static DeployToServerConfigurationTypesRegistrar getInstance() {
        return ApplicationManager.getApplication().getService(DeployToServerConfigurationTypesRegistrar.class);
    }

    @SuppressWarnings("unchecked")
    public synchronized <S extends ServerConfiguration> DeployToServerConfigurationType<S> getConfigurationType(
            ServerType<S> type) {
        return (DeployToServerConfigurationType<S>) types.computeIfAbsent(type, serverType -> {
            var configuration = new DeployToServerConfigurationType<>(serverType);
            ConfigurationType.CONFIGURATION_TYPE_EP.register(configuration);
            return configuration;
        });
    }
}

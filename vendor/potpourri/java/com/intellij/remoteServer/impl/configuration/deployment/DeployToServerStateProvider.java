package com.intellij.remoteServer.impl.configuration.deployment;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.Executor;
import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.remoteServer.configuration.RemoteServer;
import com.intellij.remoteServer.configuration.deployment.DeploymentConfiguration;
import com.intellij.remoteServer.configuration.deployment.DeploymentSource;

public interface DeployToServerStateProvider {
    ExtensionPointName<DeployToServerStateProvider> EP_NAME =
        new ExtensionPointName<>("com.intellij.remoteServer.deploymentConfiguration.stateProvider");

    RunProfileState getState(RemoteServer<?> server, Executor executor, ExecutionEnvironment environment,
            DeploymentSource source, DeploymentConfiguration configuration) throws ExecutionException;

    static RunProfileState getFirstNotNullState(RemoteServer<?> server, Executor executor,
            ExecutionEnvironment environment, DeploymentSource source, DeploymentConfiguration configuration)
            throws ExecutionException {
        for (var provider : EP_NAME.getExtensionList()) {
            var state = provider.getState(server, executor, environment, source, configuration);
            if (state != null) return state;
        }
        return null;
    }
}

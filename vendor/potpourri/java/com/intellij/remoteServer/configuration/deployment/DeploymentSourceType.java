package com.intellij.remoteServer.configuration.deployment;

import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import org.jdom.Element;

public abstract class DeploymentSourceType<S extends DeploymentSource> {
    public static final ExtensionPointName<DeploymentSourceType<?>> EP_NAME =
        new ExtensionPointName<>("com.intellij.remoteServer.deploymentSource.type");
    private final String id;

    protected DeploymentSourceType(String id) { this.id = id; }
    public final String getId() { return id; }
    public abstract S load(Element element, Project project);
    public abstract void save(S source, Element element);
    public void setBuildBeforeRunTask(RunConfiguration configuration, S source) {}
    public boolean isEditableInDumbMode() { return false; }
}

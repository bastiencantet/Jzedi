package com.intellij.remoteServer.configuration.deployment;

import com.intellij.openapi.project.Project;
import java.io.File;
import javax.swing.Icon;
import org.jdom.Element;

public class SingletonDeploymentSourceType extends DeploymentSourceType<DeploymentSource> {
    private final String name;
    private final DeploymentSource source;

    public SingletonDeploymentSourceType(String id, String name, Icon icon) {
        super(id);
        this.name = name;
        source = new DeploymentSource() {
            @Override public File getFile() { return null; }
            @Override public String getFilePath() { return null; }
            @Override public String getPresentableName() { return name; }
            @Override public Icon getIcon() { return icon; }
            @Override public boolean isValid() { return true; }
            @Override public boolean isArchive() { return false; }
            @Override public DeploymentSourceType<?> getType() { return SingletonDeploymentSourceType.this; }
        };
    }

    protected static <T extends SingletonDeploymentSourceType> T findExtension(Class<? extends T> type) {
        return EP_NAME.findExtension(type);
    }

    public final String getPresentableName() { return name; }
    public DeploymentSource getSingletonSource() { return source; }
    @Override public void save(DeploymentSource source, Element element) {}
    @Override public DeploymentSource load(Element element, Project project) { return source; }
}

package com.intellij.remoteServer.configuration.deployment;

import java.io.File;
import javax.swing.Icon;

public interface DeploymentSource {
    File getFile();
    String getFilePath();
    String getPresentableName();
    Icon getIcon();
    boolean isValid();
    boolean isArchive();
    DeploymentSourceType<?> getType();
}

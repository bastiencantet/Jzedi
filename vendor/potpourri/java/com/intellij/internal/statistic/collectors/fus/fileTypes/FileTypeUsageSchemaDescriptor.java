package com.intellij.internal.statistic.collectors.fus.fileTypes;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public interface FileTypeUsageSchemaDescriptor {
    boolean describes(Project project, VirtualFile file);
}

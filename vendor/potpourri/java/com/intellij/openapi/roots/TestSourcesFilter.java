package com.intellij.openapi.roots;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public abstract class TestSourcesFilter {
    public static boolean isTestSources(VirtualFile file, Project project) {
        return ProjectRootAccess.owns(project) && ProjectFileIndex.getInstance(project).isInTestSourceContent(file);
    }

    public abstract boolean isTestSource(VirtualFile file, Project project);
}

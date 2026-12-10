package com.intellij.openapi.roots;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.libraries.LibraryTablesRegistrar;
import com.intellij.openapi.util.ModificationTracker;

public class ProjectRootManager implements ModificationTracker {
    private final Project project;

    protected ProjectRootManager(Project project) { this.project = project; }

    public static ProjectRootManager getInstance(Project project) {
        return project.getService(ProjectRootManager.class);
    }

    @Override public long getModificationCount() {
        return LibraryTablesRegistrar.getInstance().getModificationCount(project);
    }
}

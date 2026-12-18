package com.intellij.openapi.roots.ex;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.RootsChangeRescanningInfo;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.List;

public abstract class ProjectRootManagerEx extends ProjectRootManager {
    public static ProjectRootManagerEx getInstanceEx(Project project) {
        return (ProjectRootManagerEx) ProjectRootManager.getInstance(project);
    }

    public abstract void addProjectJdkListener(ProjectJdkListener listener);
    public abstract void removeProjectJdkListener(ProjectJdkListener listener);
    public abstract void makeRootsChange(Runnable change, boolean fileTypes, boolean fireEvents);
    public abstract void makeRootsChange(Runnable change, RootsChangeRescanningInfo rescanning);
    public abstract AutoCloseable withRootsChange(RootsChangeRescanningInfo rescanning);
    public abstract List<VirtualFile> markRootsForRefresh();
    public abstract void mergeRootsChangesDuring(Runnable change);
    public abstract void clearScopesCachesForModules();

    @FunctionalInterface
    public interface ProjectJdkListener { void projectJdkChanged(); }
}

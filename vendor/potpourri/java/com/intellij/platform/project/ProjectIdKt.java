package com.intellij.platform.project;
import com.intellij.openapi.project.Project;
import potpourri.WindowPool;

public final class ProjectIdKt {
    public static ProjectId projectId(Project project) { return new ProjectId(project); }
    public static Project findProjectOrNull(ProjectId id) {
        var project = id.project();
        if (project == null || project.isDisposed()) return null;
        var owner = WindowPool.callerWindowOwner();
        if (owner != null && WindowPool.windowProjectOf(owner) != project) return null;
        return project;
    }
}

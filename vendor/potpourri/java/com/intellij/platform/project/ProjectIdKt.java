package com.intellij.platform.project;
import com.intellij.openapi.project.Project;

public final class ProjectIdKt {
    public static ProjectId projectId(Project project) { return new ProjectId(project); }
    public static Project findProjectOrNull(ProjectId id) { return id.project(); }
}

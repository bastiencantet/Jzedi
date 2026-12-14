package com.intellij.platform.project;

import com.intellij.openapi.project.Project;
import java.util.Objects;

public final class ProjectIdKt {
    public static ProjectId projectId(Project project) {
        var id = projectIdOrNull(project);
        if (id == null) throw new IllegalStateException("Project has no live local RPC owner");
        return id;
    }

    public static ProjectId projectIdOrNull(Project project) {
        var id = new ProjectId(Objects.requireNonNull(project));
        return id.project() == null ? null : id;
    }

    public static Project findProjectOrNull(ProjectId id) {
        return id.project();
    }
}

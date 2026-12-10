package com.intellij.psi.search;

import com.intellij.openapi.project.Project;

public final class ProjectScope {
    private ProjectScope() {}
    public static GlobalSearchScope getProjectScope(Project project) {
        return GlobalSearchScope.projectScope(project);
    }
}

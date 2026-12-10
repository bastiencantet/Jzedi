package com.intellij.psi.search.scope.packageSet;

import com.intellij.openapi.project.Project;

public final class NamedScopeManager extends NamedScopesHolder {
    public static NamedScopeManager getInstance(Project project) {
        return project.getService(NamedScopeManager.class);
    }
}

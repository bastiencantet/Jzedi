package com.intellij.packageDependencies;

import com.intellij.openapi.project.Project;
import com.intellij.psi.search.scope.packageSet.NamedScope;
import com.intellij.psi.search.scope.packageSet.NamedScopesHolder;

public final class DependencyValidationManager extends NamedScopesHolder {
    public DependencyValidationManager(Project project) {
        super(new NamedScope("All", (file, holder) -> file != null && file.isValid() && file.getProject() == project));
    }

    public static DependencyValidationManager getInstance(Project project) {
        return project.getService(DependencyValidationManager.class);
    }
}

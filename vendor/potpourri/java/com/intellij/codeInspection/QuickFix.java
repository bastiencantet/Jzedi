package com.intellij.codeInspection;

import com.intellij.openapi.application.WriteActionAware;
import com.intellij.openapi.project.Project;

public interface QuickFix<D extends CommonProblemDescriptor> extends WriteActionAware {
    QuickFix<?>[] EMPTY_ARRAY = new QuickFix<?>[0];

    default String getName() { return getFamilyName(); }
    String getFamilyName();
    void applyFix(Project project, D descriptor);
}

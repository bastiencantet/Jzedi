package com.intellij.execution.filters;

import com.intellij.openapi.project.Project;

@FunctionalInterface
public interface HyperlinkInfo {
    void navigate(Project project);
}

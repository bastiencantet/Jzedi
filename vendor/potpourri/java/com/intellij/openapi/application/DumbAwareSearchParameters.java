package com.intellij.openapi.application;

public interface DumbAwareSearchParameters extends com.intellij.util.QueryParameters {
    @Override com.intellij.openapi.project.Project getProject();
}

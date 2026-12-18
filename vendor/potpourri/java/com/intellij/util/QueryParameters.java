package com.intellij.util;

public interface QueryParameters {
    default com.intellij.openapi.project.Project getProject() { return null; }
    default boolean isQueryValid() { return true; }
}

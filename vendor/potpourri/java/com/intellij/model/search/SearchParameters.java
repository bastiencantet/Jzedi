package com.intellij.model.search;

public interface SearchParameters<R> {
    com.intellij.openapi.project.Project getProject();
    boolean areValid();
}

package com.intellij.openapi.project;

public interface Project {
    String getName();
    default boolean isDisposed() { return false; }
}

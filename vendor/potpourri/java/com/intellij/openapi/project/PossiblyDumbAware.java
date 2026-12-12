package com.intellij.openapi.project;

public interface PossiblyDumbAware {
    default boolean isDumbAware() { return this instanceof DumbAware; }
}

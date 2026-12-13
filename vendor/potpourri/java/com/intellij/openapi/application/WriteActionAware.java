package com.intellij.openapi.application;

public interface WriteActionAware {
    default boolean startInWriteAction() { return true; }
}

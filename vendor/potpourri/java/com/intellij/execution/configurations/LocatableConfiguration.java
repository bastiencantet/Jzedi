package com.intellij.execution.configurations;

public interface LocatableConfiguration extends RunConfiguration {
    boolean isGeneratedName();
    default String suggestedName() { return null; }
}

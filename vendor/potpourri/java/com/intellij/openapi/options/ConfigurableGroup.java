package com.intellij.openapi.options;

public interface ConfigurableGroup extends Configurable.Composite {
    String getDisplayName();
    default String getDescription() { return null; }
}

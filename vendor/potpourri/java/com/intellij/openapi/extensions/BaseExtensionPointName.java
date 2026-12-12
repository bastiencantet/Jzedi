package com.intellij.openapi.extensions;

public abstract class BaseExtensionPointName<T> {
    private final String name;

    protected BaseExtensionPointName(String name) { this.name = name; }

    public final String getName() { return name; }

    @Override public String toString() { return name == null ? super.toString() : name; }
}

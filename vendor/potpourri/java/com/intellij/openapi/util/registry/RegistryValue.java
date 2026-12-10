package com.intellij.openapi.util.registry;

public final class RegistryValue {
    private final String value;

    RegistryValue(String value) { this.value = value; }

    public boolean asBoolean() { return Boolean.parseBoolean(value); }
}

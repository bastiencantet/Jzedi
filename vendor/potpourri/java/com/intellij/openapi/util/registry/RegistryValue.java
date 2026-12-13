package com.intellij.openapi.util.registry;

public final class RegistryValue {
    private final String key;
    private final String value;

    RegistryValue(String key, String value) {
        this.key = key;
        this.value = value;
    }

    public boolean asBoolean() { return Boolean.parseBoolean(value); }

    public int asInteger() {
        if (value == null) {
            throw new java.util.MissingResourceException("Unknown registry key: " + key, Registry.class.getName(), key);
        }
        return Integer.parseInt(value);
    }
}

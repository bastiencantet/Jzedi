package com.intellij.openapi.util.registry;

import java.util.MissingResourceException;

public final class RegistryValue {
    private final String key;
    private final String value;

    RegistryValue(String key, String value) {
        this.key = key;
        this.value = value;
    }

    public String getKey() { return key; }
    public String asString() { return required(); }
    @Override public String toString() { return key + "=" + value; }

    public boolean asBoolean() { return Boolean.parseBoolean(value); }
    public int asInteger() { return Integer.parseInt(required()); }
    public double asDouble() { return Double.parseDouble(required()); }
    public boolean isBoolean() { return "true".equals(value) || "false".equals(value); }

    private String required() {
        if (value == null) throw new MissingResourceException("Unknown registry key: " + key, Registry.class.getName(), key);
        return value;
    }
}

package com.intellij.openapi.util.registry;

import com.intellij.openapi.application.ApplicationManager;

public interface RegistryManager {
    Companion Companion = new Companion();
    final class Companion {
        private final RegistryManager instance = new RegistryManager() {};
        public RegistryManager getInstance() { return instance; }
    }

    static RegistryManager getInstance() { return Companion.getInstance(); }

    default String stringValue(String key, String fallback) {
        var app = (ApplicationManager) ApplicationManager.getApplication();
        var value = app.declaredValue("@registryKey:" + key);
        return value == null ? fallback : value;
    }

    default int intValue(String key, int fallback) {
        try { return Integer.parseInt(stringValue(key, null)); }
        catch (NumberFormatException invalid) { return fallback; }
    }

    default boolean is(String key, boolean fallback) {
        return switch (stringValue(key, "")) {
            case "true" -> true;
            case "false" -> false;
            default -> fallback;
        };
    }
}

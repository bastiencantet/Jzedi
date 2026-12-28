package com.intellij.openapi.util.registry;

import com.intellij.openapi.application.ApplicationManager;
import java.util.MissingResourceException;
import kotlin.coroutines.Continuation;

public interface RegistryManager {
    Companion Companion = new Companion();
    final class Companion {
        private final RegistryManager instance = new RegistryManager() {};
        public RegistryManager getInstance() { return instance; }

        public Object getInstanceAsync(Continuation<? super RegistryManager> continuation) {
            // The bridge's registry is available without suspending the caller.
            return getInstance();
        }
    }

    static RegistryManager getInstance() { return Companion.getInstance(); }

    default RegistryValue get(String key) {
        return new RegistryValue(key, stringValue(key, null));
    }

    default String stringValue(String key) {
        String value = stringValue(key, null);
        if (value == null) {
            throw new MissingResourceException("Unknown registry key: " + key, Registry.class.getName(), key);
        }
        return value;
    }

    default String stringValue(String key, String fallback) {
        var value = ApplicationManager.declaredValueForCaller("@registryKey:" + key);
        if (value == null) value = potpourri.PlatformLibrary.registryDefault(key);
        return value == null ? fallback : value;
    }

    default int intValue(String key, int fallback) {
        try { return Integer.parseInt(stringValue(key, null)); }
        catch (NumberFormatException invalid) { return fallback; }
    }

    default int intValue(String key) { return Integer.parseInt(stringValue(key)); }

    default boolean is(String key) { return get(key).asBoolean(); }

    default boolean is(String key, boolean fallback) {
        return switch (stringValue(key, "")) {
            case "true" -> true;
            case "false" -> false;
            default -> fallback;
        };
    }
}

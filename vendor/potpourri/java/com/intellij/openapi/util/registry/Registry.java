package com.intellij.openapi.util.registry;

public final class Registry {
    public static final Companion Companion = new Companion();

    public static boolean is(String key) { return RegistryManager.getInstance().is(key); }
    public static boolean is(String key, boolean fallback) { return RegistryManager.getInstance().is(key, fallback); }
    public static RegistryValue get(String key) { return RegistryManager.getInstance().get(key); }
    public static String stringValue(String key) { return RegistryManager.getInstance().stringValue(key); }

    public static final class Companion {
        public boolean is(String key) { return Registry.is(key); }
        public boolean is(String key, boolean fallback) { return Registry.is(key, fallback); }
        public RegistryValue get(String key) { return Registry.get(key); }
        public String stringValue(String key) { return Registry.stringValue(key); }
    }
}

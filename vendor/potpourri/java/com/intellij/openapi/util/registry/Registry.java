package com.intellij.openapi.util.registry;
public final class Registry {
    public static final Companion Companion = new Companion();
    public static boolean is(String key, boolean fallback) { return fallback; }
    public static final class Companion {
        public boolean is(String key, boolean fallback) { return Registry.is(key, fallback); }
    }
}

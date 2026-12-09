package com.intellij.openapi.extensions;

import java.util.concurrent.ConcurrentHashMap;

public final class PluginId implements Comparable<PluginId> {
    private static final ConcurrentHashMap<String, PluginId> ids = new ConcurrentHashMap<>();
    public static final Companion Companion = new Companion();
    public static final class Companion {
        public PluginId getId(String value) { return PluginId.getId(value); }
    }
    private final String value;
    private PluginId(String value) { this.value = value; }
    public static PluginId getId(String value) { return ids.computeIfAbsent(value, PluginId::new); }
    public static PluginId findId(String value) { return ids.get(value); }
    public String getIdString() { return value; }
    @Override public int compareTo(PluginId other) { return value.compareTo(other.value); }
    @Override public String toString() { return value; }
}

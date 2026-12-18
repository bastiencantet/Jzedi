package com.intellij.codeInsight.daemon;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Computable;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class HighlightDisplayKey {
    private static final class Registry {
        final ConcurrentHashMap<String, HighlightDisplayKey> entries = new ConcurrentHashMap<>();
    }

    private final String name;
    private final String id;
    private Computable<String> displayName;
    private String alternativeId;

    public HighlightDisplayKey(String name, String id) {
        this.name = Objects.requireNonNull(name);
        this.id = Objects.requireNonNull(id);
    }

    private static ConcurrentHashMap<String, HighlightDisplayKey> entries() {
        return ApplicationManager.getApplication().getService(Registry.class).entries;
    }

    public static HighlightDisplayKey find(String name) { return name == null ? null : entries().get(name); }
    public static HighlightDisplayKey findById(String id) {
        for (var key : entries().values()) if (key.id.equals(id) || Objects.equals(key.alternativeId, id)) return key;
        return null;
    }

    public static HighlightDisplayKey register(String name, String displayName, String id) {
        return register(name, () -> displayName, id);
    }

    public static HighlightDisplayKey register(String name, Computable<String> displayName, String id) {
        return register(name, displayName, id, null);
    }

    public static HighlightDisplayKey register(String name, Computable<String> displayName, String id, String alternativeId) {
        var key = new HighlightDisplayKey(name, id);
        key.displayName = displayName;
        key.alternativeId = alternativeId;
        return entries().putIfAbsent(name, key) == null ? key : null;
    }

    public static void unregister(String name) { entries().remove(name); }
    public static HighlightDisplayKey findOrRegister(String name, String displayName) {
        return findOrRegister(name, displayName, name);
    }
    public static HighlightDisplayKey findOrRegister(String name, String displayName, String id) {
        return entries().computeIfAbsent(name, ignored -> {
            var key = new HighlightDisplayKey(name, id);
            key.displayName = () -> displayName;
            return key;
        });
    }

    public static String getDisplayNameByKey(HighlightDisplayKey key) {
        return key == null || key.displayName == null ? null : key.displayName.compute();
    }
    public static String getAlternativeID(HighlightDisplayKey key) { return key == null ? null : key.alternativeId; }
    public String getShortName() { return name; }
    public String getID() { return id; }
    @Override public String toString() { return name; }
}

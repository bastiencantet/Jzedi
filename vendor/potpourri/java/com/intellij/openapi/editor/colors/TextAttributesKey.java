package com.intellij.openapi.editor.colors;

import com.intellij.openapi.editor.markup.TextAttributes;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class TextAttributesKey implements Comparable<TextAttributesKey> {
    public static final TextAttributesKey[] EMPTY_ARRAY = new TextAttributesKey[0];
    private static final ConcurrentHashMap<String, TextAttributesKey> KEYS = new ConcurrentHashMap<>();
    private static final String TEMP_PREFIX = "TEMP::";

    private final String name;
    private final TextAttributes defaults;
    private final TextAttributesKey fallback;

    private TextAttributesKey(String name, TextAttributes defaults, TextAttributesKey fallback) {
        this.name = name;
        this.defaults = defaults;
        this.fallback = fallback;
    }

    public static TextAttributesKey find(String name) {
        return KEYS.computeIfAbsent(name, key -> new TextAttributesKey(key, null, null));
    }

    public static TextAttributesKey createTextAttributesKey(String name) { return find(name); }

    public static TextAttributesKey createTextAttributesKey(String name, TextAttributesKey fallback) {
        for (var candidate = fallback; candidate != null; candidate = candidate.fallback) {
            if (candidate.name.equals(name)) throw new IllegalArgumentException("Text attributes fallback cycle for " + name);
        }
        return getOrCreate(name, null, fallback);
    }

    public static TextAttributesKey createTextAttributesKey(String name, TextAttributes defaults) {
        return getOrCreate(name, defaults, null);
    }

    private static TextAttributesKey getOrCreate(String name, TextAttributes defaults, TextAttributesKey fallback) {
        return KEYS.compute(name, (key, previous) -> {
            if (previous == null) return new TextAttributesKey(key, defaults, fallback);
            if ((defaults == null || defaults.equals(previous.defaults))
                    && (fallback == null || fallback.equals(previous.fallback))) return previous;
            return new TextAttributesKey(key, defaults == null ? previous.defaults : defaults,
                    fallback == null ? previous.fallback : fallback);
        });
    }

    public static TextAttributesKey createTempTextAttributesKey(String name, TextAttributes defaults) {
        return createTextAttributesKey(TEMP_PREFIX + Objects.requireNonNull(name), defaults);
    }

    public static boolean isTemp(TextAttributesKey key) { return key.name.startsWith(TEMP_PREFIX); }
    public static void removeTextAttributesKey(String name) { KEYS.remove(name); }
    public static List<TextAttributesKey> getAllKeys() { return List.copyOf(KEYS.values()); }
    public String getExternalName() { return name; }
    public TextAttributes getDefaultAttributes() {
        for (var key = this; key != null; key = key.fallback) {
            if (key.defaults != null) return key.defaults;
        }
        return null;
    }
    public TextAttributesKey getFallbackAttributeKey() { return fallback; }
    @Override public int compareTo(TextAttributesKey other) { return name.compareTo(other.name); }
    @Override public boolean equals(Object other) {
        return other instanceof TextAttributesKey key && name.equals(key.name);
    }
    @Override public int hashCode() { return name.hashCode(); }
    @Override public String toString() { return name; }
}

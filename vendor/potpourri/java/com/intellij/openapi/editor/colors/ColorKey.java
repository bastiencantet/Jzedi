package com.intellij.openapi.editor.colors;

import com.intellij.openapi.util.Key;
import java.awt.Color;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

public final class ColorKey implements Comparable<ColorKey> {
    public static final Key<Function<ColorKey, Color>> FUNCTION_KEY = Key.create("COLOR_KEY_FUNCTION");
    private static final ConcurrentHashMap<String, ColorKey> KEYS = new ConcurrentHashMap<>();

    private final String name;
    private final Color defaultColor;
    private final ColorKey fallback;

    private ColorKey(String name, Color defaultColor, ColorKey fallback) {
        this.name = name;
        this.defaultColor = defaultColor;
        this.fallback = fallback;
    }

    public static ColorKey find(String name) { return KEYS.computeIfAbsent(name, key -> new ColorKey(key, null, null)); }
    public static ColorKey createColorKey(String name) { return find(name); }

    public static ColorKey createColorKey(String name, Color defaultColor) {
        return KEYS.compute(name, (key, previous) -> {
            if (previous != null && Objects.equals(previous.defaultColor, defaultColor)) return previous;
            return new ColorKey(key, defaultColor, previous == null ? null : previous.fallback);
        });
    }

    public static ColorKey createColorKeyWithFallback(String name, ColorKey fallback) {
        for (var candidate = fallback; candidate != null; candidate = candidate.fallback) {
            if (candidate.name.equals(name)) throw new IllegalArgumentException("Color fallback cycle for " + name);
        }
        return KEYS.compute(name, (key, previous) -> {
            if (previous != null && Objects.equals(previous.fallback, fallback)) return previous;
            return new ColorKey(key, previous == null ? null : previous.defaultColor, fallback);
        });
    }

    public String getExternalName() { return name; }
    public Color getDefaultColor() { return defaultColor; }
    public ColorKey getFallbackColorKey() { return fallback; }
    @Override public int compareTo(ColorKey other) { return name.compareTo(other.name); }
    @Override public boolean equals(Object other) { return other instanceof ColorKey key && name.equals(key.name); }
    @Override public int hashCode() { return name.hashCode(); }
    @Override public String toString() { return name; }
}

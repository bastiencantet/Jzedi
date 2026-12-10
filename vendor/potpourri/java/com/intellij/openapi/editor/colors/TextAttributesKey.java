package com.intellij.openapi.editor.colors;

import com.intellij.openapi.editor.markup.TextAttributes;
import java.util.Objects;

public final class TextAttributesKey implements Comparable<TextAttributesKey> {
    public static final TextAttributesKey[] EMPTY_ARRAY = new TextAttributesKey[0];
    private final String name;
    private final TextAttributes defaults;
    private final TextAttributesKey fallback;

    private TextAttributesKey(String name, TextAttributes defaults, TextAttributesKey fallback) {
        this.name = Objects.requireNonNull(name);
        this.defaults = defaults;
        this.fallback = fallback;
    }

    public static TextAttributesKey createTextAttributesKey(String name) {
        return new TextAttributesKey(name, null, null);
    }

    public static TextAttributesKey createTextAttributesKey(String name, TextAttributesKey fallback) {
        return new TextAttributesKey(name, null, fallback);
    }

    public static TextAttributesKey createTextAttributesKey(String name, TextAttributes defaults) {
        return new TextAttributesKey(name, defaults, null);
    }

    public String getExternalName() { return name; }
    public TextAttributes getDefaultAttributes() {
        return defaults == null && fallback != null ? fallback.getDefaultAttributes() : defaults;
    }
    public TextAttributesKey getFallbackAttributeKey() { return fallback; }
    @Override public int compareTo(TextAttributesKey other) { return name.compareTo(other.name); }
    @Override public boolean equals(Object other) {
        return other instanceof TextAttributesKey key && name.equals(key.name);
    }
    @Override public int hashCode() { return name.hashCode(); }
    @Override public String toString() { return name; }
}

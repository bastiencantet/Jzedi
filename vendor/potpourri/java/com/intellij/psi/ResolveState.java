package com.intellij.psi;

import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.KeyWithDefaultValue;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable resolution hints. Keys belong to the plugin that allocated them. */
public class ResolveState {
    private static final ResolveState INITIAL = new ResolveState();
    private final Map<Key<?>, Object> values;

    public ResolveState() { this(Map.of()); }
    private ResolveState(Map<Key<?>, Object> values) { this.values = values; }
    public static ResolveState initial() { return INITIAL; }

    public <T> ResolveState put(Key<T> key, T value) {
        Objects.requireNonNull(key);
        if (values.containsKey(key) && values.get(key) == value) return this;
        var copy = new IdentityHashMap<>(values);
        copy.put(key, value);
        return new ResolveState(copy);
    }

    public ResolveState putAll(ResolveState other) {
        if (other == this || other.values.isEmpty()) return this;
        if (values.isEmpty()) return other;
        var copy = new IdentityHashMap<>(values);
        copy.putAll(other.values);
        return new ResolveState(copy);
    }

    @SuppressWarnings("unchecked")
    public <T> T get(Key<T> key) {
        Objects.requireNonNull(key);
        if (!values.containsKey(key) && key instanceof KeyWithDefaultValue<?> preset)
            return (T) preset.getDefaultValue();
        return (T) values.get(key);
    }
}

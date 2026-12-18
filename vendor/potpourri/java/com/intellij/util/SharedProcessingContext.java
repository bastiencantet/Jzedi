package com.intellij.util;

import com.intellij.openapi.util.Key;
import java.util.HashMap;
import java.util.Map;

public class SharedProcessingContext {
    private final Map<Object, Object> values = new HashMap<>();
    private final Map<Key<?>, Map<Object, Object>> scoped = new HashMap<>();

    public synchronized Object get(String key) { return values.get(key); }
    public synchronized void put(String key, Object value) { values.put(key, value); }

    public synchronized <T> void put(Key<T> key, T value) { values.put(key, value); }

    @SuppressWarnings("unchecked")
    public synchronized <T> T get(Key<T> key) {
        return (T) values.get(key);
    }

    @SuppressWarnings("unchecked")
    public synchronized <T> T get(Key<T> key, Object scope) {
        var entries = scoped.get(key);
        return entries == null ? null : (T) entries.get(scope);
    }

    public synchronized <T> void put(Key<T> key, Object scope, T value) {
        scoped.computeIfAbsent(key, ignored -> new HashMap<>()).put(scope, value);
    }
}

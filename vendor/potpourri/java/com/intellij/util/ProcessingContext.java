package com.intellij.util;

import com.intellij.openapi.util.Key;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public class ProcessingContext {
    private final Map<Object, Object> values = new HashMap<>();
    private SharedProcessingContext shared;

    public ProcessingContext() {}

    public ProcessingContext(SharedProcessingContext shared) {
        this.shared = Objects.requireNonNull(shared);
    }

    public SharedProcessingContext getSharedContext() {
        if (shared == null) shared = new SharedProcessingContext();
        return shared;
    }

    public void put(Object key, Object value) {
        values.put(Objects.requireNonNull(key), Objects.requireNonNull(value));
    }

    public <T> void put(Key<T> key, T value) {
        values.put(Objects.requireNonNull(key), value);
    }

    public Object get(Object key) {
        return values.get(Objects.requireNonNull(key));
    }

    @SuppressWarnings("unchecked")
    public <T> T get(Key<T> key) {
        return (T) get((Object) key);
    }
}

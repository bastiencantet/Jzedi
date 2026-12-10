package com.intellij.openapi.components;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

public abstract class BaseState {
    private final AtomicLong changes = new AtomicLong();
    public long getModificationCount() { return changes.get(); }
    public void incrementModificationCount() { changes.incrementAndGet(); }

    protected StoredPropertyBase<Boolean> property(boolean value) { return new StoredPropertyBase<>(this, value); }
    protected StoredPropertyBase<Integer> property(int value) { return new StoredPropertyBase<>(this, value); }
    protected StoredPropertyBase<String> string(String value) { return new StoredPropertyBase<>(this, value); }
    public static StoredPropertyBase<String> string$default(BaseState state, String value, int mask, Object marker) {
        return state.string((mask & 1) != 0 ? null : value);
    }
    protected <T> StoredPropertyBase<List<T>> list() { return new StoredPropertyBase<>(this, new ArrayList<>()); }
    protected <K,V> StoredPropertyBase<Map<K,V>> linkedMap() {
        return new StoredPropertyBase<>(this, new LinkedHashMap<>());
    }
    protected StoredPropertyBase<Set<String>> stringSet() { return new StoredPropertyBase<>(this, new LinkedHashSet<>()); }
}

package com.intellij.util.containers;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MultiMap<K, V> implements Serializable {
    private static final long serialVersionUID = 1L;
    protected final Map<K, Collection<V>> myMap = new HashMap<>();

    protected Collection<V> createCollection() { return new ArrayList<>(); }
    protected Collection<V> createEmptyCollection() { return List.of(); }

    public final Collection<V> get(K key) {
        var existing = myMap.get(key);
        return existing == null ? createEmptyCollection() : existing;
    }

    public final Collection<V> getModifiable(K key) {
        return myMap.computeIfAbsent(key, ignored -> createCollection());
    }

    public final void putValue(K key, V value) { getModifiable(key).add(value); }
    public final void putValues(K key, Collection<? extends V> values) { getModifiable(key).addAll(values); }
    public final Set<K> keySet() { return myMap.keySet(); }
    public final boolean isEmpty() { return myMap.isEmpty(); }
    public final void clear() { myMap.clear(); }
}

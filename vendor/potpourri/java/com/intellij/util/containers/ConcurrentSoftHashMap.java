package com.intellij.util.containers;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.SoftReference;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

/** Keys may be reclaimed under memory pressure. Values stay strong until their key is retired. */
final class ConcurrentSoftHashMap<K, V> extends AbstractMap<K, V> implements ConcurrentMap<K, V> {
    private final ReferenceQueue<K> collected = new ReferenceQueue<>();
    private final ConcurrentHashMap<SoftKey<K>, V> entries = new ConcurrentHashMap<>();

    private static final class SoftKey<K> extends SoftReference<K> {
        private final int hash;

        SoftKey(K key, ReferenceQueue<K> queue) {
            super(Objects.requireNonNull(key), queue);
            hash = key.hashCode();
        }

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object other) {
            if (this == other) return true;
            Object key = get();
            return key != null && (other instanceof SoftKey<?> ref ? key.equals(ref.get())
                    : other instanceof Lookup lookup && key.equals(lookup.key));
        }
    }

    private void purge() {
        // A cleared key compares equal only to itself. Late delivery cannot evict a replacement.
        for (var ref = collected.poll(); ref != null; ref = collected.poll()) entries.remove(ref);
    }

    // Temporary lookup keys hold the caller's key strongly without registering a reference.
    private record Lookup(Object key) {
        Lookup { Objects.requireNonNull(key); }
        @Override public int hashCode() { return key.hashCode(); }
        @Override public boolean equals(Object other) {
            return other instanceof SoftKey<?> ref ? key.equals(ref.get())
                    : other instanceof Lookup lookup && key.equals(lookup.key);
        }
    }

    @Override public V get(Object key) {
        purge();
        return entries.get(new Lookup(key));
    }

    @Override public boolean containsKey(Object key) { return get(key) != null; }

    @Override public V remove(Object key) {
        purge();
        return entries.remove(new Lookup(key));
    }

    @Override public boolean remove(Object key, Object value) {
        purge();
        return entries.remove(new Lookup(key), Objects.requireNonNull(value));
    }

    private <T> T update(K key, Function<SoftKey<K>, T> operation) {
        purge();
        try {
            return operation.apply(new SoftKey<>(key, collected));
        } finally {
            Reference.reachabilityFence(key);
        }
    }

    @Override public V put(K key, V value) {
        return update(key, ref -> entries.put(ref, value));
    }

    @Override public V putIfAbsent(K key, V value) {
        return update(key, ref -> entries.putIfAbsent(ref, value));
    }

    @Override public V computeIfAbsent(K key, Function<? super K, ? extends V> mapping) {
        Objects.requireNonNull(mapping);
        return update(key, ref -> entries.computeIfAbsent(ref, ignored -> mapping.apply(key)));
    }

    @Override public boolean replace(K key, V oldValue, V newValue) {
        return update(key, ref -> entries.replace(ref, oldValue, newValue));
    }

    @Override public V replace(K key, V value) {
        return update(key, ref -> entries.replace(ref, value));
    }

    @Override public void clear() {
        entries.clear();
        purge();
    }

    @Override public int size() {
        purge();
        return entries.size();
    }

    @Override public Set<Entry<K, V>> entrySet() {
        return new AbstractSet<>() {
            @Override public int size() { return ConcurrentSoftHashMap.this.size(); }
            @Override public void clear() { ConcurrentSoftHashMap.this.clear(); }

            @Override public boolean remove(Object item) {
                return item instanceof Entry<?, ?> entry
                        && ConcurrentSoftHashMap.this.remove(entry.getKey(), entry.getValue());
            }

            @Override public Iterator<Entry<K, V>> iterator() {
                purge();
                var source = entries.entrySet().iterator();
                return new Iterator<>() {
                    private Entry<K, V> pending;
                    private K last;

                    @Override public boolean hasNext() {
                        while (pending == null && source.hasNext()) {
                            var entry = source.next();
                            K key = entry.getKey().get();
                            if (key == null) continue;
                            pending = new SimpleEntry<>(key, entry.getValue()) {
                                @Override public V setValue(V value) {
                                    ConcurrentSoftHashMap.this.put(getKey(), value);
                                    return super.setValue(value);
                                }
                            };
                        }
                        return pending != null;
                    }

                    @Override public Entry<K, V> next() {
                        if (!hasNext()) throw new NoSuchElementException();
                        var result = pending;
                        pending = null;
                        last = result.getKey();
                        return result;
                    }

                    @Override public void remove() {
                        if (last == null) throw new IllegalStateException();
                        ConcurrentSoftHashMap.this.remove(last);
                        last = null;
                    }
                };
            }
        };
    }
}

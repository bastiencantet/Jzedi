package com.intellij.util.containers;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.SoftReference;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

final class ConcurrentSoftValueMap<K, V> extends AbstractMap<K, V> implements ConcurrentMap<K, V> {
    private final ConcurrentHashMap<K, SoftValue<K, V>> values = new ConcurrentHashMap<>();
    private final ReferenceQueue<V> collected = new ReferenceQueue<>();

    private static final class SoftValue<K, V> extends SoftReference<V> {
        final K key;
        SoftValue(K key, V value, ReferenceQueue<V> queue) {
            super(Objects.requireNonNull(value), queue);
            this.key = key;
        }
    }

    private void purge() {
        for (var reference = collected.poll(); reference != null; reference = collected.poll()) {
            var value = (SoftValue<?, ?>)reference;
            values.remove(value.key, value);
        }
    }

    private static <V> V unwrap(SoftReference<V> value) { return value == null ? null : value.get(); }

    @Override public V get(Object key) {
        purge();
        var reference = values.get(key);
        V value = unwrap(reference);
        if (value == null && reference != null) values.remove(key, reference);
        return value;
    }

    @Override public boolean containsKey(Object key) { return get(key) != null; }

    @Override public V put(K key, V value) {
        purge();
        return unwrap(values.put(key, new SoftValue<>(key, value, collected)));
    }

    @Override public V remove(Object key) {
        purge();
        return unwrap(values.remove(key));
    }

    @Override public V putIfAbsent(K key, V value) {
        purge();
        var replacement = new SoftValue<>(key, value, collected);
        while (true) {
            var previous = values.putIfAbsent(key, replacement);
            if (previous == null) return null;
            V live = previous.get();
            if (live != null) return live;
            if (values.replace(key, previous, replacement)) return null;
        }
    }

    @Override public boolean remove(Object key, Object expected) {
        Objects.requireNonNull(expected);
        purge();
        while (true) {
            var reference = values.get(key);
            V current = unwrap(reference);
            if (current == null || !expected.equals(current)) return false;
            if (values.remove(key, reference)) return true;
        }
    }

    @Override public V replace(K key, V value) {
        return replaceInternal(key, null, value);
    }

    @Override public boolean replace(K key, V oldValue, V newValue) {
        return replaceInternal(key, Objects.requireNonNull(oldValue), newValue) != null;
    }

    private V replaceInternal(K key, V expected, V value) {
        purge();
        var replacement = new SoftValue<>(key, value, collected);
        while (true) {
            var reference = values.get(key);
            V current = unwrap(reference);
            if (current == null || expected != null && !expected.equals(current)) return null;
            if (values.replace(key, reference, replacement)) return current;
        }
    }

    @Override public void clear() { values.clear(); purge(); }
    @Override public int size() {
        purge();
        int count = 0;
        for (var reference : values.values()) if (reference.get() != null) count++;
        return count;
    }

    @Override public Set<Entry<K, V>> entrySet() {
        return new AbstractSet<>() {
            @Override public int size() { return ConcurrentSoftValueMap.this.size(); }
            @Override public void clear() { ConcurrentSoftValueMap.this.clear(); }
            @Override public boolean remove(Object object) {
                if (!(object instanceof Entry<?, ?> entry) || entry.getValue() == null) return false;
                return ConcurrentSoftValueMap.this.remove(entry.getKey(), entry.getValue());
            }
            @Override public Iterator<Entry<K, V>> iterator() {
                purge();
                var backing = values.values().iterator();
                return new Iterator<>() {
                    private K key;
                    private V value;
                    private K last;
                    @Override public boolean hasNext() {
                        while (value == null && backing.hasNext()) {
                            var reference = backing.next();
                            key = reference.key;
                            value = reference.get();
                        }
                        return value != null;
                    }
                    @Override public Entry<K, V> next() {
                        if (!hasNext()) throw new NoSuchElementException();
                        var entry = new SimpleEntry<K, V>(key, value) {
                            @Override public V setValue(V updated) {
                                ConcurrentSoftValueMap.this.put(getKey(), updated);
                                return super.setValue(updated);
                            }
                        };
                        last = key;
                        key = null;
                        value = null;
                        return entry;
                    }
                    @Override public void remove() {
                        if (last == null) throw new IllegalStateException();
                        ConcurrentSoftValueMap.this.remove(last);
                        last = null;
                    }
                };
            }
        };
    }
}

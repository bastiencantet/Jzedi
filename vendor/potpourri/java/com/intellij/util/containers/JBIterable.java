package com.intellij.util.containers;

import com.intellij.openapi.util.Condition;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class JBIterable<T> implements Iterable<T> {
    private final Iterable<? extends T> source;

    private JBIterable(Iterable<? extends T> source) { this.source = source; }

    public static <T> JBIterable<T> from(Iterable<? extends T> source) {
        return new JBIterable<>(source);
    }

    @SuppressWarnings("unchecked")
    @Override public Iterator<T> iterator() { return (Iterator<T>) source.iterator(); }

    public JBIterable<T> filter(Condition<? super T> predicate) {
        var filtered = new ArrayList<T>();
        for (T value : this) if (predicate.value(value)) filtered.add(value);
        return from(filtered);
    }

    public List<T> toList() {
        var values = new ArrayList<T>();
        for (T value : this) values.add(value);
        return values;
    }

    public int size() {
        int count = 0;
        for (T value : this) count++;
        return count;
    }

    public T first() {
        var iterator = iterator();
        return iterator.hasNext() ? iterator.next() : null;
    }

    public T single() {
        var iterator = iterator();
        if (!iterator.hasNext()) return null;
        T value = iterator.next();
        return iterator.hasNext() ? null : value;
    }

    public T last() {
        T last = null;
        for (T value : this) last = value;
        return last;
    }
}

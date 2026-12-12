package com.intellij.util.containers;

import com.intellij.openapi.util.Condition;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Function;

public final class JBIterable<T> implements Iterable<T> {
    private final Iterable<? extends T> source;

    private JBIterable(Iterable<? extends T> source) { this.source = source; }

    public static <T> JBIterable<T> from(Iterable<? extends T> source) {
        return new JBIterable<>(source);
    }

    @SuppressWarnings("unchecked")
    @Override public Iterator<T> iterator() { return (Iterator<T>) source.iterator(); }

    public JBIterable<T> filter(Condition<? super T> predicate) {
        return filterAndMap(Objects.requireNonNull(predicate), Function.identity());
    }

    public <R> JBIterable<R> filter(Class<R> type) {
        Objects.requireNonNull(type);
        return filterAndMap(type::isInstance, type::cast);
    }

    private <R> JBIterable<R> filterAndMap(Condition<? super T> keep, Function<? super T, ? extends R> convert) {
        return from(() -> new Iterator<R>() {
            private final Iterator<T> input = JBIterable.this.iterator();
            private T match;
            private boolean ready;

            @Override public boolean hasNext() {
                while (!ready && input.hasNext()) {
                    T value = input.next();
                    if (keep.value(value)) {
                        match = value;
                        ready = true;
                    }
                }
                return ready;
            }

            @Override public R next() {
                if (!hasNext()) throw new NoSuchElementException();
                T value = match;
                match = null;
                ready = false;
                return convert.apply(value);
            }
        });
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

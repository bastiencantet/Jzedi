package com.intellij.util.containers;

import com.intellij.util.Function;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ContainerUtil {
    private ContainerUtil() {}

    private static final class ConcurrentArrayList<E> extends CopyOnWriteArrayList<E>
        implements ConcurrentList<E> {}

    public static <T extends Comparable<? super T>> List<T> sorted(Collection<? extends T> values) {
        var copy = new ArrayList<T>(values);
        copy.sort(null);
        return java.util.Collections.unmodifiableList(copy);
    }

    public static <T, R> List<R> map(Collection<? extends T> values, Function<? super T, ? extends R> transform) {
        var result = new ArrayList<R>(values.size());
        for (T value : values) result.add(transform.fun(value));
        return result;
    }

    @SafeVarargs
    public static <T> List<T> append(List<? extends T> values, T... appended) {
        Objects.requireNonNull(values);
        Objects.requireNonNull(appended);
        // The SDK exposes the original list when there is nothing to append.
        if (appended.length == 0) {
            @SuppressWarnings("unchecked")
            List<T> original = (List<T>) values;
            return original;
        }
        return new AbstractList<>() {
            @Override public T get(int index) {
                int prefix = values.size();
                return index < prefix ? values.get(index) : appended[index - prefix];
            }

            @Override public int size() { return values.size() + appended.length; }
        };
    }

    public static <T, R> List<R> mapNotNull(Collection<? extends T> values,
                                             Function<? super T, ? extends R> transform) {
        Objects.requireNonNull(transform);
        var result = new ArrayList<R>(values.size());
        for (T value : values) {
            R mapped = transform.fun(value);
            if (mapped != null) result.add(mapped);
        }
        return result.isEmpty() ? List.of() : Collections.unmodifiableList(result);
    }

    public static <T> T getFirstItem(List<? extends T> values) {
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    public static <T> T getFirstItem(Collection<? extends T> values) {
        return values == null || values.isEmpty() ? null : values.iterator().next();
    }

    public static <T> List<T> notNullize(List<T> values) {
        return values == null ? Collections.emptyList() : values;
    }

    public static <K, V> Map<K, V> notNullize(Map<K, V> values) {
        return values == null ? Collections.emptyMap() : values;
    }

    public static <K, V> java.util.concurrent.ConcurrentMap<K, V> createConcurrentSoftValueMap() {
        return new ConcurrentSoftValueMap<>();
    }

    public static <E> List<E> createLockFreeCopyOnWriteList() { return new CopyOnWriteArrayList<>(); }

    public static <E> ConcurrentList<E> createConcurrentList() { return new ConcurrentArrayList<>(); }
}

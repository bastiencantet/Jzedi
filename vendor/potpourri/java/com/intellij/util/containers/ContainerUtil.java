package com.intellij.util.containers;

import com.intellij.openapi.util.Condition;
import com.intellij.util.Function;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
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

    @SafeVarargs
    public static <T> List<T> concat(List<? extends T>... lists) {
        requireArgument(lists, "lists");
        return concatenatedView(Arrays.asList(lists));
    }

    public static <T> List<T> concat(List<List<? extends T>> lists) {
        requireArgument(lists, "lists");
        return concatenatedView(new ArrayList<>(lists));
    }

    public static <T> List<T> concat(List<? extends T> first, List<? extends T> second) {
        requireArgument(first, "first");
        requireArgument(second, "second");
        if (first.isEmpty()) return second.isEmpty() ? List.of() : originalList(second);
        if (second.isEmpty()) return originalList(first);
        int boundary = first.size();
        int size = boundary + second.size();
        return new AbstractList<>() {
            @Override public T get(int index) {
                Objects.checkIndex(index, size);
                return index < boundary ? first.get(index) : second.get(index - boundary);
            }

            @Override public int size() { return size; }
        };
    }

    public static <T> List<T> concat(Iterable<? extends Collection<? extends T>> collections) {
        requireArgument(collections, "collections");
        var result = new ArrayList<T>();
        for (var collection : collections) result.addAll(collection);
        return result.isEmpty() ? List.of() : Collections.unmodifiableList(result);
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> originalList(List<? extends T> list) { return (List<T>) list; }

    private static <T> List<T> concatenatedView(List<? extends List<? extends T>> lists) {
        if (lists.size() == 1) {
            var only = lists.get(0);
            if (only == null) throw new IllegalStateException("The concatenated list is null");
            return originalList(only);
        }
        int size = lists.stream().mapToInt(List::size).sum();
        if (size == 0) return List.of();
        return new AbstractList<>() {
            @Override public T get(int index) {
                Objects.checkIndex(index, size);
                for (var list : lists) {
                    if (index < list.size()) return list.get(index);
                    index -= list.size();
                }
                throw new IndexOutOfBoundsException("Concatenated lists changed size");
            }

            @Override public int size() { return size; }
        };
    }

    public static <T> List<T> filter(T[] values, Condition<? super T> condition) {
        requireArgument(values, "values");
        return filter(Arrays.asList(values), condition);
    }

    public static <T> List<T> filter(Collection<? extends T> values, Condition<? super T> condition) {
        requireArgument(values, "values");
        requireArgument(condition, "condition");
        var result = new ArrayList<T>();
        for (T value : values) {
            if (condition.value(value)) result.add(value);
        }
        return result.isEmpty() ? List.of() : Collections.unmodifiableList(result);
    }

    public static <T> boolean exists(T[] values, Condition<? super T> condition) {
        requireArgument(values, "values");
        return exists(Arrays.asList(values), condition);
    }

    public static <T> boolean exists(Iterable<? extends T> values, Condition<? super T> condition) {
        requireArgument(values, "values");
        requireArgument(condition, "condition");
        for (T value : values) {
            if (condition.value(value)) return true;
        }
        return false;
    }

    private static void requireArgument(Object value, String name) {
        if (value == null) throw new IllegalArgumentException(name + " must not be null");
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

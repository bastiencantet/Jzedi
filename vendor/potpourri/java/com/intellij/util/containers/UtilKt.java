package com.intellij.util.containers;

import java.util.List;

public final class UtilKt {
    private UtilKt() {}
    public static <T> kotlin.Pair<T, List<T>> headTail(List<T> values) {
        if (values.isEmpty()) throw new java.util.NoSuchElementException("Empty list");
        return new kotlin.Pair<>(values.get(0), values.subList(1, values.size()));
    }

    public static <T> kotlin.Pair<T, List<T>> headTailOrNull(List<T> values) {
        return values.isEmpty() ? null : headTail(values);
    }

    public static <T> List<T> nullize(List<T> values) {
        return values == null || values.isEmpty() ? null : values;
    }

    public static <T> void addIfNotNull(List<? super T> list, T value) {
        if (value != null) list.add(value);
    }
}

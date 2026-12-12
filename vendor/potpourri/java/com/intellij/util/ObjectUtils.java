package com.intellij.util;

public final class ObjectUtils {
    private ObjectUtils() {}

    public static <T> T notNull(T value, T fallback) {
        return value != null ? value : fallback;
    }

    public static <T> T tryCast(Object value, Class<T> type) {
        if (type == null) throw new IllegalArgumentException("Expected a target class");
        return type.isInstance(value) ? type.cast(value) : null;
    }
}

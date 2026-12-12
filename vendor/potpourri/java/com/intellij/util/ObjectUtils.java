package com.intellij.util;

public final class ObjectUtils {
    private ObjectUtils() {}

    public static <T> T notNull(T value, T fallback) {
        return value != null ? value : fallback;
    }
}

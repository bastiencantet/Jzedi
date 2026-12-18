package com.intellij.util;

import java.io.File;
import java.util.Collection;
import java.util.Objects;

public final class ArrayUtilRt {
    public static final byte[] EMPTY_BYTE_ARRAY = new byte[0];
    public static final Object[] EMPTY_OBJECT_ARRAY = new Object[0];
    public static final String[] EMPTY_STRING_ARRAY = new String[0];

    public static final char[] EMPTY_CHAR_ARRAY = new char[0];
    public static final int[] EMPTY_INT_ARRAY = new int[0];
    public static final File[] EMPTY_FILE_ARRAY = new File[0];

    private ArrayUtilRt() {}

    public static <T> int find(T[] array, T value) {
        if (array == null) throw new IllegalArgumentException("Expected an array");
        return indexOf(array, value, 0, array.length);
    }

    public static <T> int indexOf(T[] array, T value, int start, int end) {
        if (array == null) throw new IllegalArgumentException("Expected an array");
        for (int i = start; i < end; i++) {
            if (Objects.equals(value, array[i])) return i;
        }
        return -1;
    }

    public static String[] toStringArray(Collection<String> collection) {
        return collection == null || collection.isEmpty()
                ? EMPTY_STRING_ARRAY
                : collection.toArray(EMPTY_STRING_ARRAY);
    }
}

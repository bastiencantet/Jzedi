package com.intellij.util;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Objects;

public final class ArrayUtil {
    public static final byte[] EMPTY_BYTE_ARRAY = ArrayUtilRt.EMPTY_BYTE_ARRAY;
    public static final Object[] EMPTY_OBJECT_ARRAY = ArrayUtilRt.EMPTY_OBJECT_ARRAY;
    public static final String[] EMPTY_STRING_ARRAY = ArrayUtilRt.EMPTY_STRING_ARRAY;

    private ArrayUtil() {}

    public static String[] mergeArrays(String[] first, String... second) {
        return mergeArrays(first, second, String[]::new);
    }

    public static <T> T[] mergeArrays(T[] first, T[] second) {
        Class<?> left = first.getClass().getComponentType();
        Class<?> right = second.getClass().getComponentType();
        Class<?> element = left.isAssignableFrom(right) ? left : right;
        return mergeArrays(first, second, size -> {
            @SuppressWarnings("unchecked")
            var result = (T[]) Array.newInstance(element, size);
            return result;
        });
    }

    public static <T> T[] mergeArrays(T[] first, T[] second, ArrayFactory<? extends T> factory) {
        Objects.requireNonNull(factory);
        if (first.length == 0) return Objects.requireNonNull(second);
        if (second.length == 0) return first;
        T[] result = factory.create(Math.addExact(first.length, second.length));
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    public static <T> T[] append(T[] array, T element, Class<T> componentType) {
        if (array == null || componentType == null) {
            throw new IllegalArgumentException("Array and component type are required");
        }
        @SuppressWarnings("unchecked")
        T[] result = (T[]) Array.newInstance(componentType, array.length + 1);
        System.arraycopy(array, 0, result, 0, array.length);
        result[array.length] = element;
        return result;
    }

    public static <T> T getFirstElement(T[] array) {
        return isEmpty(array) ? null : array[0];
    }

    @SafeVarargs
    public static <T> boolean contains(T value, T... array) {
        if (array == null) throw new IllegalArgumentException("Expected an array");
        for (T candidate : array) {
            if (Objects.equals(value, candidate)) return true;
        }
        return false;
    }

    // Compiled callers link this descriptor separately from the generic overload.
    public static boolean contains(String value, String... array) {
        return contains((Object) value, (Object[]) array);
    }

    public static <T> boolean isEmpty(T[] array) {
        return array == null || array.length == 0;
    }

    public static int indexOf(int[] array, int value) {
        if (array == null) throw new IllegalArgumentException("Expected an int array");
        for (int i = 0; i < array.length; i++) {
            if (array[i] == value) return i;
        }
        return -1;
    }

    public static String[] toStringArray(Collection<String> collection) {
        return ArrayUtilRt.toStringArray(collection);
    }
}

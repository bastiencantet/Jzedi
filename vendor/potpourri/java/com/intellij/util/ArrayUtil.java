package com.intellij.util;

import java.io.File;
import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;
import java.util.function.BiPredicate;

public final class ArrayUtil {
    public static final byte[] EMPTY_BYTE_ARRAY = ArrayUtilRt.EMPTY_BYTE_ARRAY;
    public static final Object[] EMPTY_OBJECT_ARRAY = ArrayUtilRt.EMPTY_OBJECT_ARRAY;
    public static final String[] EMPTY_STRING_ARRAY = ArrayUtilRt.EMPTY_STRING_ARRAY;

    public static final File[] EMPTY_FILE_ARRAY = ArrayUtilRt.EMPTY_FILE_ARRAY;
    public static final int[] EMPTY_INT_ARRAY = ArrayUtilRt.EMPTY_INT_ARRAY;
    public static final ArrayFactory<String> STRING_ARRAY_FACTORY = ArrayUtil::newStringArray;
    public static final ArrayFactory<Object> OBJECT_ARRAY_FACTORY = ArrayUtil::newObjectArray;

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

    public static <T> T[] append(T[] array, T element) {
        return append(array, element, getComponentType(array));
    }

    public static <T> T[] append(T[] array, T element, ArrayFactory<? extends T> factory) {
        T[] result = factory.create(array.length + 1);
        System.arraycopy(array, 0, result, 0, array.length);
        result[array.length] = element;
        return result;
    }

    public static int[] append(int[] array, int value) {
        int[] result = Arrays.copyOf(array, array.length + 1);
        result[array.length] = value;
        return result;
    }

    public static <T> T[] prepend(T element, T[] array) {
        return prepend(element, array, size -> newArray(getComponentType(array), size));
    }

    public static <T> T[] prepend(T element, T[] array, ArrayFactory<? extends T> factory) {
        T[] result = factory.create(array.length + 1);
        System.arraycopy(array, 0, result, 1, array.length);
        result[0] = element;
        return result;
    }

    public static <T> T[] insert(T[] array, int index, T value) {
        T[] result = newArray(getComponentType(array), array.length + 1);
        System.arraycopy(array, 0, result, 0, index);
        result[index] = value;
        System.arraycopy(array, index, result, index + 1, array.length - index);
        return result;
    }

    public static <T> T[] remove(T[] array, int index) {
        if (index < 0 || index >= array.length) throw new IllegalArgumentException("Invalid array index: " + index);
        T[] result = newArray(getComponentType(array), array.length - 1);
        System.arraycopy(array, 0, result, 0, index);
        System.arraycopy(array, index + 1, result, index, array.length - index - 1);
        return result;
    }

    public static <T> T[] remove(T[] array, T value) {
        int index = indexOf(array, value);
        return index < 0 ? array : remove(array, index);
    }

    public static <T> T[] realloc(T[] array, int length, ArrayFactory<? extends T> factory) {
        if (length == array.length) return array;
        T[] result = factory.create(length);
        System.arraycopy(array, 0, result, 0, Math.min(array.length, length));
        return result;
    }

    public static int[] realloc(int[] array, int length) {
        if (length == 0) return EMPTY_INT_ARRAY;
        return length == array.length ? array : Arrays.copyOf(array, length);
    }

    public static Object[] toObjectArray(Collection<?> values) {
        return values.toArray(EMPTY_OBJECT_ARRAY);
    }

    public static <T> T[] toObjectArray(Collection<? extends T> values, Class<T> type) {
        return values.toArray(newArray(type, values.size()));
    }

    public static <T> T[] toObjectArray(Class<T> type, Object... values) {
        T[] result = newArray(type, values.length);
        System.arraycopy(values, 0, result, 0, values.length);
        return result;
    }

    public static int[] toIntArray(Collection<Integer> values) {
        int[] result = newIntArray(values.size());
        int index = 0;
        for (int value : values) result[index++] = value;
        return result;
    }

    public static <T> T[] mergeCollections(Collection<? extends T> first, Collection<? extends T> second,
                                           ArrayFactory<? extends T> factory) {
        T[] result = factory.create(first.size() + second.size());
        int index = 0;
        for (T value : first) result[index++] = value;
        for (T value : second) result[index++] = value;
        return result;
    }

    public static <T> T[] mergeArrayAndCollection(T[] array, Collection<? extends T> values,
                                                   ArrayFactory<? extends T> factory) {
        if (values.isEmpty()) return array;
        T[] tail;
        try {
            tail = values.toArray(factory.create(values.size()));
        } catch (ArrayStoreException invalid) {
            throw new RuntimeException("Collection contains elements incompatible with the array type", invalid);
        }
        return mergeArrays(array, tail, factory);
    }

    public static byte[] mergeArrays(byte[] first, byte[] second) {
        if (first.length == 0) return second;
        if (second.length == 0) return first;
        var result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    public static int[] mergeArrays(int[] first, int[] second) {
        if (first.length == 0) return second;
        if (second.length == 0) return first;
        var result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    @SuppressWarnings("unchecked")
    public static <T> Class<T> getComponentType(T[] array) {
        return (Class<T>) array.getClass().getComponentType();
    }

    @SuppressWarnings("unchecked")
    public static <T> T[] newArray(Class<T> type, int length) {
        return (T[]) Array.newInstance(type, length);
    }

    public static int[] newIntArray(int length) {
        return length == 0 ? EMPTY_INT_ARRAY : new int[length];
    }

    public static String[] newStringArray(int length) {
        return length == 0 ? EMPTY_STRING_ARRAY : new String[length];
    }

    public static Object[] newObjectArray(int length) {
        return length == 0 ? EMPTY_OBJECT_ARRAY : new Object[length];
    }

    public static <T> T[] reverseArray(T[] array) {
        T[] result = array.clone();
        for (int i = 0; i < result.length / 2; i++) swap(result, i, result.length - 1 - i);
        return result;
    }

    public static <T> T[] copyOf(T[] array) {
        return array == null ? null : array.clone();
    }

    public static <T> void swap(T[] array, int first, int second) {
        T value = array[first];
        array[first] = array[second];
        array[second] = value;
    }

    public static <T> void rotateLeft(T[] array, int first, int last) {
        T value = array[first];
        System.arraycopy(array, first + 1, array, first, last - first);
        array[last] = value;
    }

    public static <T> void rotateRight(T[] array, int first, int last) {
        T value = array[last];
        System.arraycopy(array, first, array, first + 1, last - first);
        array[first] = value;
    }

    public static <T> T getLastElement(T[] array) {
        return isEmpty(array) ? null : array[array.length - 1];
    }

    public static int indexOf(Object[] array, Object value) {
        if (array == null) throw new IllegalArgumentException("Expected an array");
        return ArrayUtilRt.indexOf(array, value, 0, array.length);
    }

    public static <T> int find(T[] array, T value) {
        return ArrayUtilRt.find(array, value);
    }

    public static <T> int indexOf(T[] array, T value, BiPredicate<? super T, ? super T> equality) {
        for (int i = 0; i < array.length; i++) {
            if (equality.test(array[i], value)) return i;
        }
        return -1;
    }

    public static int indexOf(byte[] array, byte[] pattern, int start) {
        for (int i = start; i <= array.length - pattern.length; i++) {
            if (startsWith(array, i, pattern)) return i;
        }
        return -1;
    }

    public static <T> int lastIndexOf(T[] array, T value) {
        for (int i = array.length - 1; i >= 0; i--) {
            if (Objects.equals(array[i], value)) return i;
        }
        return -1;
    }

    public static <T> int indexOfIdentity(T[] array, T value) {
        for (int i = 0; i < array.length; i++) {
            if (array[i] == value) return i;
        }
        return -1;
    }

    public static <T> boolean areEqual(T[] first, T[] second, BiPredicate<? super T, ? super T> equality) {
        if (first == second) return true;
        if (first.length != second.length) return false;
        for (int i = 0; i < first.length; i++) {
            if (!equality.test(first[i], second[i])) return false;
        }
        return true;
    }

    public static <T> boolean startsWith(T[] array, T[] prefix) {
        if (prefix.length > array.length) return false;
        return Arrays.equals(array, 0, prefix.length, prefix, 0, prefix.length);
    }

    public static boolean startsWith(byte[] array, int start, byte[] prefix) {
        if (prefix.length > array.length - start) return false;
        return Arrays.equals(array, start, start + prefix.length, prefix, 0, prefix.length);
    }

    public static int lexicographicCompare(int[] first, int[] second) {
        return Integer.signum(Arrays.compare(Objects.requireNonNull(first), Objects.requireNonNull(second)));
    }

    public static int lexicographicCompare(String[] first, String[] second) {
        for (int i = 0; i < Math.max(first.length, second.length); i++) {
            String left = i < first.length ? first[i] : null;
            String right = i < second.length ? second[i] : null;
            if (left == null) return -1;
            if (right == null) return 1;
            int order = left.compareToIgnoreCase(right);
            if (order != 0) return order;
        }
        return 0;
    }

    public static int max(int[] values) {
        int max = Integer.MIN_VALUE;
        for (int value : values) max = Math.max(max, value);
        return max;
    }

    // BEGIN GENERATED API ADAPTERS
    public static int find(int[] array, int value) {
        return indexOf(array, value);
    }

    public static boolean startsWith(byte[] array, byte[] prefix) {
        return startsWith(array, 0, prefix);
    }
    // END GENERATED API ADAPTERS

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

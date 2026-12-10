package com.intellij.util;

import java.util.Collection;

public final class ArrayUtilRt {
    public static final byte[] EMPTY_BYTE_ARRAY = new byte[0];
    public static final Object[] EMPTY_OBJECT_ARRAY = new Object[0];
    public static final String[] EMPTY_STRING_ARRAY = new String[0];

    private ArrayUtilRt() {}

    public static String[] toStringArray(Collection<String> collection) {
        return collection == null || collection.isEmpty()
                ? EMPTY_STRING_ARRAY
                : collection.toArray(EMPTY_STRING_ARRAY);
    }
}

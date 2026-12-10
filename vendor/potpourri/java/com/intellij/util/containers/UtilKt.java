package com.intellij.util.containers;

import java.util.List;

public final class UtilKt {
    private UtilKt() {}

    public static <T> void addIfNotNull(List<? super T> list, T value) {
        if (value != null) list.add(value);
    }
}

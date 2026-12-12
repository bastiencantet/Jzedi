package com.intellij.util.containers;

import com.intellij.util.Function;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ContainerUtil {
    private ContainerUtil() {}

    private static final class ConcurrentArrayList<E> extends CopyOnWriteArrayList<E>
        implements ConcurrentList<E> {}

    public static <T, R> List<R> map(Collection<? extends T> values, Function<? super T, ? extends R> transform) {
        var result = new ArrayList<R>(values.size());
        for (T value : values) result.add(transform.fun(value));
        return result;
    }

    public static <T> T getFirstItem(List<? extends T> values) {
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    public static <K, V> java.util.concurrent.ConcurrentMap<K, V> createConcurrentSoftValueMap() {
        return new ConcurrentSoftValueMap<>();
    }

    public static <E> List<E> createLockFreeCopyOnWriteList() { return new CopyOnWriteArrayList<>(); }

    public static <E> ConcurrentList<E> createConcurrentList() { return new ConcurrentArrayList<>(); }
}

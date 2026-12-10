package com.intellij.util.containers;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ContainerUtil {
    private ContainerUtil() {}

    private static final class ConcurrentArrayList<E> extends CopyOnWriteArrayList<E>
        implements ConcurrentList<E> {}

    public static <E> List<E> createLockFreeCopyOnWriteList() { return new CopyOnWriteArrayList<>(); }

    public static <E> ConcurrentList<E> createConcurrentList() { return new ConcurrentArrayList<>(); }
}

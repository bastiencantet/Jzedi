package com.intellij.concurrency;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class ConcurrentCollectionFactory {
    private ConcurrentCollectionFactory() {}

    public static <K, V> ConcurrentMap<K, V> createConcurrentMap() {
        return new ConcurrentHashMap<>();
    }

    public static <E> Set<E> createConcurrentSet() {
        return ConcurrentHashMap.newKeySet();
    }
}

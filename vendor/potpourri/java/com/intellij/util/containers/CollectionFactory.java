package com.intellij.util.containers;

import java.util.concurrent.ConcurrentMap;

public final class CollectionFactory {
    private CollectionFactory() {}

    public static <K, V> ConcurrentMap<K, V> createConcurrentSoftMap() {
        return new ConcurrentSoftHashMap<>();
    }
}

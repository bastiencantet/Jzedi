package com.intellij.util.indexing;

import java.util.Objects;

public class IndexId<K,V> {
    private final String name;
    protected IndexId(String name) { this.name = Objects.requireNonNull(name); }
    public final String getName() { return name; }
    @Override public String toString() { return name; }
    public static <K,V> IndexId<K,V> create(String name) { return new IndexId<>(name); }
}

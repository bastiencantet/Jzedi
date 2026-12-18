package com.intellij.util.indexing;

@FunctionalInterface
public interface DataIndexer<K,V,D> {
    java.util.Map<K,V> map(D data);
}

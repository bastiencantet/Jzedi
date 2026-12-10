package com.intellij.util;

@FunctionalInterface
public interface Producer<T> {
    T produce();
}

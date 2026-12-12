package com.intellij.util;

@FunctionalInterface
public interface ArrayFactory<T> {
    T[] create(int count);
}

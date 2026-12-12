package com.intellij.openapi.util;

@FunctionalInterface
public interface Setter<T> {
    void set(T value);
}

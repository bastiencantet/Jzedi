package com.intellij.util;

@FunctionalInterface
public interface ParameterizedRunnable<T> {
    void run(T value);
}

package com.intellij.util;

@FunctionalInterface
public interface Function<T, R> extends java.util.function.Function<T, R> {
    R fun(T value);

    @Override default R apply(T value) { return fun(value); }
}

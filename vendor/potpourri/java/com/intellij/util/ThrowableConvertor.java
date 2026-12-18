package com.intellij.util;

@FunctionalInterface
public interface ThrowableConvertor<I, O, E extends Throwable> {
    O convert(I input) throws E;
}

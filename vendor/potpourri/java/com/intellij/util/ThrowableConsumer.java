package com.intellij.util;

@FunctionalInterface
public interface ThrowableConsumer<S, T extends Throwable> {
    void consume(S value) throws T;
}

package com.intellij.util;

@FunctionalInterface
public interface ThrowablePairConsumer<P, S, T extends Throwable> {
    void consume(P first, S second) throws T;
}

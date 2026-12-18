package com.intellij.util;

@FunctionalInterface
public interface PairProcessor<A, B> {
    boolean process(A first, B second);

    static <A, B> PairProcessor<A, B> alwaysTrue() { return (first, second) -> true; }
    static <A, B> PairProcessor<A, B> alwaysFalse() { return (first, second) -> false; }
}

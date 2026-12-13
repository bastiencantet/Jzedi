package com.intellij.openapi.util;

public class Couple<T> extends Pair<T, T> {
    private static final Couple<Object> EMPTY = new Couple<>(null, null);

    public Couple(T first, T second) { super(first, second); }

    public static <T> Couple<T> of(T first, T second) { return new Couple<>(first, second); }

    @SuppressWarnings("unchecked")
    public static <T> Couple<T> getEmpty() { return (Couple<T>) EMPTY; }
}

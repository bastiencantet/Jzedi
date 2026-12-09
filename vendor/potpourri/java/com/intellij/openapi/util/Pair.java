package com.intellij.openapi.util;

import java.util.Objects;

public class Pair<A, B> {
    public final A first;
    public final B second;
    public Pair(A first, B second) { this.first = first; this.second = second; }
    public static <A,B> Pair<A,B> create(A first, B second) { return new Pair<>(first, second); }
    public static <A,B> Pair<A,B> pair(A first, B second) { return create(first, second); }
    public A getFirst() { return first; }
    public B getSecond() { return second; }
    @Override public boolean equals(Object other) {
        return other instanceof Pair<?,?> p && Objects.equals(first,p.first) && Objects.equals(second,p.second);
    }
    @Override public int hashCode() { return Objects.hash(first, second); }
}

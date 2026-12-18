package com.intellij.util;

public class EmptyQuery<T> extends CollectionQuery<T> {
    public EmptyQuery() { super(java.util.List.of()); }
    public static <T> Query<T> getEmptyQuery() { return new EmptyQuery<>(); }
}

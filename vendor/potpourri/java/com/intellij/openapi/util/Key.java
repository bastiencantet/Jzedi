package com.intellij.openapi.util;

public class Key<T> {
    private final String name;
    public Key(String name) { this.name = name; }
    public static <T> Key<T> create(String name) { return new Key<>(name); }
    public String toString() { return name; }
}

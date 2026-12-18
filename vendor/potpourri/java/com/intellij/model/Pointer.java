package com.intellij.model;

@FunctionalInterface
public interface Pointer<T> {
    T dereference();
}

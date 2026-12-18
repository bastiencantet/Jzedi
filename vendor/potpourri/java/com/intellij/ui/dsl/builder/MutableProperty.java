package com.intellij.ui.dsl.builder;

public interface MutableProperty<T> {
    T get();
    void set(T value);
}

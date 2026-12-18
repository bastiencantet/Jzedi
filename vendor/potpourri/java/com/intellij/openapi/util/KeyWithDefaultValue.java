package com.intellij.openapi.util;

import java.util.Objects;
import java.util.function.Supplier;

public abstract class KeyWithDefaultValue<T> extends Key<T> {
    public KeyWithDefaultValue(String name) { super(name); }
    public abstract T getDefaultValue();

    public static <T> KeyWithDefaultValue<T> create(String name, T value) {
        return new KeyWithDefaultValue<>(name) {
            @Override public T getDefaultValue() { return value; }
        };
    }

    public static <T> KeyWithDefaultValue<T> create(String name, Supplier<? extends T> supplier) {
        Objects.requireNonNull(supplier);
        return new KeyWithDefaultValue<>(name) {
            @Override public T getDefaultValue() { return supplier.get(); }
        };
    }
}

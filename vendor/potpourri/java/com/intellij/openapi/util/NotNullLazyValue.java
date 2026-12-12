package com.intellij.openapi.util;

import java.util.Objects;
import java.util.function.Supplier;

public abstract class NotNullLazyValue<T> implements Supplier<T> {
    private T value;

    protected abstract T compute();

    @Override public final T get() { return getValue(); }

    public synchronized T getValue() {
        if (value == null) value = Objects.requireNonNull(compute());
        return value;
    }

    public synchronized boolean isComputed() { return value != null; }

    public static <T> NotNullLazyValue<T> createValue(NotNullFactory<? extends T> factory) {
        return lazy(factory);
    }

    public static <T> NotNullLazyValue<T> createConstantValue(T value) {
        var result = NotNullLazyValue.<T>lazy(() -> value);
        result.getValue();
        return result;
    }

    public static <T> NotNullLazyValue<T> lazy(Supplier<? extends T> supplier) {
        Objects.requireNonNull(supplier);
        return new NotNullLazyValue<T>() {
            @Override protected T compute() { return supplier.get(); }
        };
    }

    public static <T> NotNullLazyValue<T> atomicLazy(Supplier<? extends T> supplier) {
        return lazy(supplier);
    }
}

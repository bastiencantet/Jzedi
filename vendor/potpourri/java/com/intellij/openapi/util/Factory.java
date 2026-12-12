package com.intellij.openapi.util;

import java.util.function.Supplier;

@FunctionalInterface
public interface Factory<T> extends Supplier<T> {
    T create();
    @Override default T get() { return create(); }
}

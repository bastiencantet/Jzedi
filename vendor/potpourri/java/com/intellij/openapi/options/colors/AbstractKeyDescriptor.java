package com.intellij.openapi.options.colors;

import java.util.Objects;
import java.util.function.Supplier;

public abstract class AbstractKeyDescriptor<T> {
    private final Supplier<String> displayName;
    private final T key;

    protected AbstractKeyDescriptor(Supplier<String> displayName, T key) {
        this.displayName = Objects.requireNonNull(displayName);
        this.key = Objects.requireNonNull(key);
    }

    public String getDisplayName() { return Objects.requireNonNull(displayName.get()); }
    public T getKey() { return key; }
}

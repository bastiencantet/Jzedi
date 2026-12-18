package com.intellij.openapi.util;

import java.util.Objects;

public final class ClassConditionKey<T> {
    private final Class<T> type;

    private ClassConditionKey(Class<T> type) { this.type = Objects.requireNonNull(type); }
    public static <T> ClassConditionKey<T> create(Class<T> type) { return new ClassConditionKey<>(type); }
    public boolean isInstance(Object value) { return type.isInstance(value); }
    @Override public String toString() { return type.getName(); }
}

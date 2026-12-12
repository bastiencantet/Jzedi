package com.intellij.openapi.util;

@FunctionalInterface
public interface NotNullFactory<T> extends Factory<T> {
    @Override T create();
}

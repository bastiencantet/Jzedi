package com.intellij.psi.util;

public interface CachedValue<T> {
    T getValue();
    CachedValueProvider<T> getValueProvider();
    boolean hasUpToDateValue();
    com.intellij.openapi.util.Getter<T> getUpToDateOrNull();
}

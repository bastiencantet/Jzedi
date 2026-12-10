package com.intellij.psi.util;

public interface CachedValue<T> {
    T getValue();
    CachedValueProvider<T> getValueProvider();
    boolean hasUpToDateValue();
}

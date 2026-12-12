package com.intellij.psi.util;

public interface ParameterizedCachedValue<T, P> {
    T getValue(P parameter);
    ParameterizedCachedValueProvider<T, P> getValueProvider();
    boolean hasUpToDateValue();
}

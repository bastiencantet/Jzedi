package com.intellij.psi.util;

@FunctionalInterface
public interface ParameterizedCachedValueProvider<T, P> {
    CachedValueProvider.Result<T> compute(P parameter);
}

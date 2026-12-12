package com.intellij.util;

@FunctionalInterface
public interface NullableFunction<Param, Result> extends Function<Param, Result> {
    @Override Result fun(Param value);
    @Override default Result apply(Param value) { return fun(value); }
}

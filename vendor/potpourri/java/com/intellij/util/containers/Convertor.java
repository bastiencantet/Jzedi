package com.intellij.util.containers;

@FunctionalInterface
public interface Convertor<Source, Result> {
    Result convert(Source value);
}

package com.intellij.util.xmlb;

@FunctionalInterface
public interface SerializationFilter {
    boolean accepts(Accessor accessor, Object bean);
}

package com.intellij.openapi.actionSystem;

@FunctionalInterface
public interface DataContext {
    DataContext EMPTY_CONTEXT = name -> null;
    Object getData(String name);
    default <T> T getData(DataKey<T> key) { return key.getData(this); }
}

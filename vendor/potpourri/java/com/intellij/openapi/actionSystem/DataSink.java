package com.intellij.openapi.actionSystem;
public interface DataSink {
    <T> void set(DataKey<T> key, T value);
}

package com.intellij.openapi.actionSystem;
public interface DataSink {
    <T> void set(DataKey<T> key, T value);

    default <T> void lazy(DataKey<T> key, kotlin.jvm.functions.Function0<? extends T> value) {
        set(key, value.invoke());
    }
}

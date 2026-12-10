package com.intellij.openapi.observable.properties;

public interface ObservableMutableProperty<T> extends ObservableProperty<T> {
    void set(T value);
}

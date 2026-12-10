package com.intellij.openapi.observable.properties;

import com.intellij.openapi.Disposable;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public interface ObservableProperty<T> {
    T get();
    void afterChange(Disposable parent, Function1<? super T, Unit> listener);

    default void afterChange(Function1<? super T, Unit> listener) {
        afterChange(null, listener);
    }
}

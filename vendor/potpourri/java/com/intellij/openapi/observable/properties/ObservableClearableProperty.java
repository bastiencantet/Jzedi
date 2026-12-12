package com.intellij.openapi.observable.properties;

import com.intellij.openapi.Disposable;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

public interface ObservableClearableProperty<T> extends ObservableMutableProperty<T> {
    void reset();
    default void afterReset(Function0<Unit> listener) { afterReset(listener, null); }
    void afterReset(Function0<Unit> listener, Disposable parent);
}

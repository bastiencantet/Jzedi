package com.intellij.openapi.observable.properties;

import kotlin.jvm.functions.Function1;

public interface AtomicMutableProperty<T> extends ObservableMutableProperty<T> {
    T updateAndGet(Function1<? super T, ? extends T> update);
}

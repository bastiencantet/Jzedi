package com.intellij.openapi.observable.properties;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.util.concurrent.CopyOnWriteArrayList;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public abstract class AbstractObservableProperty<T> implements ObservableProperty<T> {
    private final CopyOnWriteArrayList<Function1<? super T, Unit>> listeners = new CopyOnWriteArrayList<>();

    @Override public void afterChange(Disposable parent, Function1<? super T, Unit> listener) {
        listeners.add(listener);
        if (parent != null && !Disposer.tryRegister(parent, () -> listeners.remove(listener)))
            listeners.remove(listener);
    }

    protected void fireChangeEvent(T value) {
        for (var listener : listeners) listener.invoke(value);
    }
}

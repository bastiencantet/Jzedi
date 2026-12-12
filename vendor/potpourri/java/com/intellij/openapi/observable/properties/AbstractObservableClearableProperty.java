package com.intellij.openapi.observable.properties;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.util.concurrent.CopyOnWriteArrayList;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

public abstract class AbstractObservableClearableProperty<T> extends AbstractObservableProperty<T>
        implements ObservableClearableProperty<T> {
    private final CopyOnWriteArrayList<Function0<Unit>> listeners = new CopyOnWriteArrayList<>();

    @Override public void afterReset(Function0<Unit> listener, Disposable parent) {
        listeners.add(listener);
        if (parent != null && !Disposer.tryRegister(parent, () -> listeners.remove(listener))) {
            listeners.remove(listener);
        }
    }

    protected final void fireResetEvent() {
        for (var listener : listeners) listener.invoke();
    }
}

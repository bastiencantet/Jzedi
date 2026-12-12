package com.intellij.openapi.observable.properties;

import java.util.Objects;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public class AtomicLazyProperty<T> extends AbstractObservableClearableProperty<T>
        implements AtomicMutableProperty<T> {
    private final Function0<? extends T> initializer;
    private boolean initialized;
    private T value;

    public AtomicLazyProperty(Function0<? extends T> initializer) {
        this.initializer = Objects.requireNonNull(initializer);
    }

    @Override public synchronized T get() {
        if (!initialized) {
            value = initializer.invoke();
            initialized = true;
        }
        return value;
    }

    @Override public void set(T next) {
        synchronized (this) {
            value = next;
            initialized = true;
        }
        fireChangeEvent(next);
    }

    @Override public T updateAndGet(Function1<? super T, ? extends T> update) {
        T next;
        synchronized (this) {
            next = update.invoke(get());
            value = next;
        }
        fireChangeEvent(next);
        return next;
    }

    @Override public void reset() {
        synchronized (this) {
            initialized = false;
            value = null;
        }
        fireResetEvent();
    }
}

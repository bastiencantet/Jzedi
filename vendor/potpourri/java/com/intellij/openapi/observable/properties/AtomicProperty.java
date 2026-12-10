package com.intellij.openapi.observable.properties;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import kotlin.reflect.KProperty;

public class AtomicProperty<T> extends AbstractObservableProperty<T> implements ObservableMutableProperty<T> {
    private final AtomicReference<T> value;

    public AtomicProperty(T initial) { value = new AtomicReference<>(initial); }

    @Override public T get() { return value.get(); }

    @Override public void set(T next) {
        T previous = value.getAndSet(next);
        if (!Objects.equals(previous, next)) fireChangeEvent(next);
    }

    public T getValue(Object owner, KProperty<?> property) { return get(); }
    public void setValue(Object owner, KProperty<?> property, T value) { set(value); }
}

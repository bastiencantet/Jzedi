package com.intellij.util.concurrency;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import kotlin.jvm.functions.Function0;

public final class SynchronizedClearableLazy<T> implements Supplier<T> {
    private static final Object EMPTY = new Object();
    private final Function0<? extends T> factory;
    private final AtomicReference<Object> value = new AtomicReference<>(EMPTY);

    public SynchronizedClearableLazy(Function0<? extends T> factory) {
        this.factory = Objects.requireNonNull(factory);
    }

    @SuppressWarnings("unchecked")
    private T unwrap(Object current) { return current == EMPTY ? null : (T) current; }

    @Override public T get() { return getValue(); }

    public T getValue() {
        Object current = value.get();
        if (current != EMPTY) return unwrap(current);
        // Only competing initializers need this lock. A concurrent setValue wins
        // even if the initializer has entered plugin code and is still busy.
        synchronized (this) {
            return unwrap(value.updateAndGet(old -> old == EMPTY ? factory.invoke() : old));
        }
    }

    public void setValue(T replacement) { value.set(replacement); }
    public boolean isInitialized() { return value.get() != EMPTY; }
    public T getValueIfInitialized() { return unwrap(value.get()); }
    public T drop() { return unwrap(value.getAndSet(EMPTY)); }
    public boolean compareAndDrop(T expected) { return value.compareAndSet(expected, EMPTY); }

    @Override public String toString() { return value.toString(); }
}

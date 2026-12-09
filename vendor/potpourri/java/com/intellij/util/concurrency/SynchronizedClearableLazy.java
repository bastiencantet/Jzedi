package com.intellij.util.concurrency;
import kotlin.jvm.functions.Function0;

public final class SynchronizedClearableLazy<T> {
    private final Function0<T> factory;
    private boolean initialized;
    private T value;

    public SynchronizedClearableLazy(Function0<T> factory) { this.factory = factory; }
    public synchronized T getValue() {
        if (!initialized) {
            value = factory.invoke();
            initialized = true;
        }
        return value;
    }
    public synchronized boolean isInitialized() { return initialized; }
    public synchronized T getValueIfInitialized() { return value; }
    public synchronized T drop() {
        T previous = value;
        value = null;
        initialized = false;
        return previous;
    }
}

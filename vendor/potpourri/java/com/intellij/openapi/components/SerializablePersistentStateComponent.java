package com.intellij.openapi.components;

import java.util.Objects;

/** Session-scoped state, including the CAS entry point used by inline Kotlin updates. */
public abstract class SerializablePersistentStateComponent<T> implements PersistentStateComponent<T> {
    public static final Companion Companion = new Companion();
    private volatile T state;
    private long modifications;

    protected SerializablePersistentStateComponent(T initialState) {
        state = Objects.requireNonNull(initialState);
    }

    public T getState() { return state; }

    public synchronized void loadState(T value) {
        state = Objects.requireNonNull(value);
    }

    public synchronized long getStateModificationCount() { return modifications; }

    public static final class Companion {
        private Companion() {}

        public <T> boolean compareAndSet(SerializablePersistentStateComponent<T> component, T expected, T value) {
            synchronized (component) {
                if (component.state != expected) return false;
                component.state = Objects.requireNonNull(value);
                component.modifications++;
                return true;
            }
        }
    }
}

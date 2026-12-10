package com.intellij.openapi.components;

import java.util.Objects;

public abstract class SimplePersistentStateComponent<T extends BaseState> implements PersistentStateComponent<T> {
    private volatile T state;
    protected SimplePersistentStateComponent(T initial) { state = Objects.requireNonNull(initial); }
    public T getState() { return state; }
    public void loadState(T value) { state = Objects.requireNonNull(value); }
    public long getStateModificationCount() { return state.getModificationCount(); }
}

package com.intellij.openapi.components;

public interface PersistentStateComponentWithModificationTracker<T> extends PersistentStateComponent<T> {
    long getStateModificationCount();
}

package com.intellij.openapi.components;

import java.util.Objects;
import kotlin.properties.ReadWriteProperty;
import kotlin.reflect.KProperty;

public class StoredPropertyBase<T> implements ReadWriteProperty<Object, T> {
    private final BaseState owner;
    private volatile T value;

    StoredPropertyBase(BaseState owner, T initial) {
        this.owner = owner;
        value = initial;
    }

    public ReadWriteProperty<Object, T> provideDelegate(Object receiver, KProperty<?> property) { return this; }
    public T getValue(Object receiver, KProperty<?> property) { return value; }
    public synchronized void setValue(Object receiver, KProperty<?> property, T next) {
        if (Objects.equals(value, next)) return;
        value = next;
        owner.incrementModificationCount();
    }
}

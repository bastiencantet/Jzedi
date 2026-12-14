package com.intellij.openapi.components;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import kotlin.reflect.KProperty;

public abstract class BaseState {
    private final AtomicLong changes = new AtomicLong();
    public long getModificationCount() { return changes.get(); }
    public void incrementModificationCount() { changes.incrementAndGet(); }

    protected StoredPropertyBase<Boolean> property(boolean value) { return new StoredPropertyBase<>(this, value); }
    protected StoredPropertyBase<Integer> property(int value) { return new StoredPropertyBase<>(this, value); }
    protected StoredPropertyBase<String> string(String value) { return new StoredPropertyBase<>(this, value); }
    public static StoredPropertyBase<String> string$default(BaseState state, String value, int mask, Object marker) {
        return state.string((mask & 1) != 0 ? null : value);
    }
    public final <T extends Enum<?>> StoredPropertyBase<T> doEnum(T defaultValue, Class<T> enumType) {
        var type = Objects.requireNonNull(enumType, "enumType");
        return new StoredPropertyBase<T>(this, type.cast(defaultValue)) {
            @Override public void setValue(Object receiver, KProperty<?> property, T next) {
                super.setValue(receiver, property, next == null ? defaultValue : type.cast(next));
            }
        };
    }

    public static <T extends Enum<?>> StoredPropertyBase<T> doEnum$default(
            BaseState state, T value, Class<T> enumType, int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        return state.doEnum((mask & 1) != 0 ? null : value, enumType);
    }

    protected <T> StoredPropertyBase<List<T>> list() { return new StoredPropertyBase<>(this, new ArrayList<>()); }
    protected <K,V> StoredPropertyBase<Map<K,V>> linkedMap() {
        return new StoredPropertyBase<>(this, new LinkedHashMap<>());
    }
    protected StoredPropertyBase<Set<String>> stringSet() { return new StoredPropertyBase<>(this, new LinkedHashSet<>()); }
}

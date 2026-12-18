package com.intellij.openapi.util;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class UserDataHolderBase implements UserDataHolderEx {
    // Most elements never receive copyable data. Keep an immutable snapshot only on demand.
    private static final Key<Map<Key<?>, Object>> COPYABLE = Key.create("copyable.user.data");
    private ConcurrentHashMap<Key<?>, Object> data = new ConcurrentHashMap<>();
    @SuppressWarnings("unchecked")
    public <T> T getUserData(Key<T> key) { return (T) data.get(key); }
    public <T> void putUserData(Key<T> key, T value) {
        if (value == null) data.remove(key); else data.put(key, value);
    }
    @SuppressWarnings("unchecked")
    public <T> T putUserDataIfAbsent(Key<T> key, T value) {
        return (T) data.computeIfAbsent(key, k -> value);
    }

    @SuppressWarnings("unchecked")
    public <T> T getCopyableUserData(Key<T> key) {
        Objects.requireNonNull(key);
        var snapshot = getUserData(COPYABLE);
        return snapshot == null ? null : (T) snapshot.get(key);
    }

    @SuppressWarnings("unchecked")
    public <T> void putCopyableUserData(Key<T> key, T value) {
        Objects.requireNonNull(key);
        data.compute(COPYABLE, (ignored, current) -> {
            var snapshot = (Map<Key<?>, Object>) current;
            if ((snapshot == null ? null : snapshot.get(key)) == value) return current;
            var updated = snapshot == null ? new HashMap<Key<?>, Object>() : new HashMap<>(snapshot);
            if (value == null) updated.remove(key);
            else updated.put(key, value);
            return updated.isEmpty() ? null : Map.copyOf(updated);
        });
    }

    public void copyUserDataTo(UserDataHolderBase target) {
        target.data.putAll(data);
    }

    public void copyCopyableDataTo(UserDataHolderBase target) {
        target.putUserData(COPYABLE, getUserData(COPYABLE));
    }

    public boolean isCopyableDataEqual(UserDataHolderBase other) {
        return Objects.equals(getUserData(COPYABLE), other.getUserData(COPYABLE));
    }

    public boolean isUserDataEmpty() { return data.isEmpty(); }

    @Override protected Object clone() {
        try {
            var copy = (UserDataHolderBase) super.clone();
            copy.data = new ConcurrentHashMap<>();
            copyCopyableDataTo(copy);
            return copy;
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }

    protected void clearUserData() { data.clear(); }
    public <T> boolean replace(Key<T> key, T oldValue, T newValue) {
        if (oldValue == null) return newValue == null ? !data.containsKey(key) : data.putIfAbsent(key, newValue) == null;
        return newValue == null ? data.remove(key, oldValue) : data.replace(key, oldValue, newValue);
    }
}

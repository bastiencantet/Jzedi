package com.intellij.openapi.util;
import java.util.concurrent.ConcurrentHashMap;
public class UserDataHolderBase implements UserDataHolderEx {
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
    @Override protected Object clone() {
        try {
            var copy = (UserDataHolderBase) super.clone();
            copy.data = new ConcurrentHashMap<>();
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

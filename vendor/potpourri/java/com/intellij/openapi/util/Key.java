package com.intellij.openapi.util;

public class Key<T> {
    private final String name;
    public Key(String name) { this.name = name; }
    public static <T> Key<T> create(String name) { return new Key<>(name); }
    public T get(UserDataHolder holder) { return holder == null ? null : holder.getUserData(this); }
    public void set(UserDataHolder holder, T value) {
        if (holder != null) holder.putUserData(this, value);
    }
    public T get(UserDataHolder holder, T fallback) {
        T value = get(holder);
        return value == null ? fallback : value;
    }
    public String toString() { return name; }
}

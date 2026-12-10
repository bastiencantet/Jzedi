package com.intellij.openapi.actionSystem;

import java.util.concurrent.ConcurrentHashMap;

public final class DataKey<T> {
    private static final ConcurrentHashMap<String, DataKey<?>> keys = new ConcurrentHashMap<>();
    public static final Companion Companion = new Companion();
    public static final class Companion {
        private Companion() {}
        public <T> DataKey<T> create(String name) { return DataKey.create(name); }
    }

    private final String name;
    private DataKey(String name) { this.name = name; }
    @SuppressWarnings("unchecked")
    public static <T> DataKey<T> create(String name) {
        return (DataKey<T>)keys.computeIfAbsent(name, DataKey::new);
    }
    public String getName() { return name; }
    public boolean is(String value) { return name.equals(value); }
    @SuppressWarnings("unchecked")
    public T getData(DataContext context) { return (T)context.getData(name); }
    @Override public String toString() { return name; }
}

package com.intellij.util.messages;
public final class Topic<L> {
    final Class<L> type;
    private final String name;
    public Topic(Class<L> type) { this(type.getName(), type); }
    public Topic(String name, Class<L> type) { this.name = name; this.type = type; }
    public static <T> Topic<T> create(String name, Class<T> type) { return new Topic<>(name, type); }
    public String toString() { return name; }
}

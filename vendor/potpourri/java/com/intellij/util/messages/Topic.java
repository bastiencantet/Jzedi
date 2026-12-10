package com.intellij.util.messages;

public final class Topic<L> {
    public enum BroadcastDirection { NONE, TO_CHILDREN, TO_PARENT, TO_DIRECT_CHILDREN }
    final Class<L> type;
    private final String name;
    private final BroadcastDirection direction;

    public Topic(Class<L> type) { this(type.getName(), type); }
    public Topic(Class<L> type, BroadcastDirection direction) { this(type.getName(), type, direction); }
    public Topic(String name, Class<L> type) { this(name, type, BroadcastDirection.TO_CHILDREN); }
    public Topic(String name, Class<L> type, BroadcastDirection direction) {
        this.name = name;
        this.type = type;
        this.direction = direction;
    }
    public BroadcastDirection getBroadcastDirection() { return direction; }
    public static <T> Topic<T> create(String name, Class<T> type) { return new Topic<>(name, type); }
    public static <T> Topic<T> create(String name, Class<T> type, BroadcastDirection direction) {
        return new Topic<>(name, type, direction);
    }
    public String toString() { return name; }
}

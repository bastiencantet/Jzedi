package com.intellij.util.messages;

public final class Topic<L> {
    public enum BroadcastDirection { NONE, TO_CHILDREN, TO_PARENT, TO_DIRECT_CHILDREN }
    final Class<L> type;
    private final String name;
    private final BroadcastDirection direction;
    private final boolean immediate;

    public Topic(Class<L> type) { this(type.getName(), type); }
    public Topic(Class<L> type, BroadcastDirection direction) { this(type.getName(), type, direction); }
    public Topic(String name, Class<L> type) { this(name, type, BroadcastDirection.TO_CHILDREN); }
    public Topic(Class<L> type, BroadcastDirection direction, boolean immediateDelivery) {
        this(type.getName(), type, direction, immediateDelivery);
    }
    public Topic(String name, Class<L> type, BroadcastDirection direction) { this(name, type, direction, false); }
    private Topic(String name, Class<L> type, BroadcastDirection direction, boolean immediateDelivery) {
        immediate = immediateDelivery;
        this.name = name;
        this.type = type;
        this.direction = direction;
    }
    /** The local bus delivers every message synchronously, so both values have the same effect. */
    public boolean isImmediateDelivery() { return immediate; }
    public Class<L> getListenerClass() { return type; }
    public String getDisplayName() { return name; }
    public BroadcastDirection getBroadcastDirection() { return direction; }
    public static <T> Topic<T> create(String name, Class<T> type) { return new Topic<>(name, type); }
    public static <T> Topic<T> create(String name, Class<T> type, BroadcastDirection direction) {
        return new Topic<>(name, type, direction);
    }
    public String toString() { return name; }
}

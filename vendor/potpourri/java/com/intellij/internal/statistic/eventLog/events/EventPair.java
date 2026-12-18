package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;

public record EventPair<T>(EventField<T> field, T data) {
    public EventField<T> getField() { return field; }
    public T getData() { return data; }
    public EventField<T> component1() { return field; }
    public T component2() { return data; }
    public void addData(FeatureUsageData target) { field.addData(target, data); }
    public EventPair<T> copy(EventField<T> field, T data) { return new EventPair<>(field, data); }
    public static <T> EventPair<T> copy$default(EventPair<T> source, EventField<T> field, T data, int mask, Object marker) {
        return source.copy((mask & 1) != 0 ? source.field : field, (mask & 2) != 0 ? source.data : data);
    }
    @Override public String toString() { return "EventPair(" + field.getName() + ")"; }
}

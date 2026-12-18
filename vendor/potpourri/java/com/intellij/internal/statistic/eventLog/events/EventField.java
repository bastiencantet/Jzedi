package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class EventField<T> {
    protected EventField() {}
    public EventField(DefaultConstructorMarker marker) {}
    public abstract String getName();
    public abstract String getDescription();
    public boolean getShouldBeAnonymized() { return false; }
    public abstract void addData(FeatureUsageData data, T value);
    public final EventPair<T> with(T value) { return new EventPair<>(this, value); }
}

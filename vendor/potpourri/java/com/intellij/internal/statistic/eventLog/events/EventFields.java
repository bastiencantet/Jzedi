package com.intellij.internal.statistic.eventLog.events;

public final class EventFields {
    private EventFields() {}

    public static ClassEventField Class(String name) { return new ClassEventField(name); }
}

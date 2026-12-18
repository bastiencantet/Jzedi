package com.intellij.internal.statistic.eventLog.events;

import java.util.List;

public abstract class BaseEventId {
    private final String group, name, recorder;
    public BaseEventId(String group, String name, String description, String recorder) {
        this.group = group;
        this.name = name;
        this.recorder = recorder;
    }
    public final String getEventId() { return name; }
    public final String getRecorder() { return recorder; }
    public abstract List<EventField<?>> getFields();
    @Override public String toString() { return group + "." + name; }
}

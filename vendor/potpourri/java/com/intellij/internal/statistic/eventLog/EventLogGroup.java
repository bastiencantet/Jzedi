package com.intellij.internal.statistic.eventLog;

import com.intellij.internal.statistic.IdeActivityDefinition;
import com.intellij.internal.statistic.eventLog.events.*;
import kotlin.jvm.internal.DefaultConstructorMarker;

/** Descriptors can register optional statistics without enabling telemetry in the worker. */
public final class EventLogGroup {
    public EventLogGroup(String id, int version) {}
    public EventLogGroup(String id, int version, String recorder, int mask, DefaultConstructorMarker marker) {
        this(id, version);
    }

    public static EventId registerEvent$default(EventLogGroup group, String name, String description,
                                                 int mask, Object marker) {
        return new EventId();
    }

    public static <T> EventId1<T> registerEvent$default(EventLogGroup group, String name, EventField<T> field,
                                                      String description, int mask, Object marker) {
        return new EventId1<>();
    }

    public static IdeActivityDefinition registerIdeActivity$default(
            EventLogGroup group, String name, EventField<?>[] start, EventField<?>[] end,
            IdeActivityDefinition parent, boolean hasDuration, int mask, Object marker) {
        return new IdeActivityDefinition();
    }
}

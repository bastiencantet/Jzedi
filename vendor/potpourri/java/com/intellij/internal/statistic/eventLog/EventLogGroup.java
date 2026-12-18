package com.intellij.internal.statistic.eventLog;

import com.intellij.internal.statistic.IdeActivityDefinition;
import com.intellij.internal.statistic.eventLog.events.*;
import java.util.*;
import kotlin.jvm.internal.DefaultConstructorMarker;

/** Keep event schemas local. The bridge never connects a statistics recorder. */
public class EventLogGroup {
    private final String id, recorder;
    private final int version;
    private final List<?> groupData;
    private final List<BaseEventId> events = new ArrayList<>();
    public EventLogGroup(String id, int version) { this(id, version, "FUS"); }
    public EventLogGroup(String id, int version, String recorder) { this(id, version, recorder, null); }
    public EventLogGroup(String id, int version, String recorder, String description) { this(id, version, recorder, description, List.of()); }
    public EventLogGroup(String id, int version, String recorder, String description, List<?> groupData) {
        this.id = id;
        this.version = version;
        this.recorder = recorder == null ? "FUS" : recorder;
        this.groupData = groupData == null ? List.of() : List.copyOf(groupData);
    }
    public EventLogGroup(String id, int version, String recorder, int mask, DefaultConstructorMarker marker) {
        this(id, version, (mask & 4) == 0 ? recorder : null);
    }
    public EventLogGroup(String id, int version, String recorder, String description, List<?> data, int mask, DefaultConstructorMarker marker) {
        this(id, version, (mask & 4) == 0 ? recorder : null, description, (mask & 16) == 0 ? data : null);
    }
    // Older plugin bytecode predates the optional group description.
    public EventLogGroup(String id, int version, String recorder, List<?> fields, int mask, DefaultConstructorMarker marker) {
        this(id, version, (mask & 4) == 0 ? recorder : null, null, (mask & 8) == 0 ? fields : null);
    }
    public String getId() { return id; }
    public int getVersion() { return version; }
    public String getRecorder() { return recorder; }
    public List<?> getGroupData() { return groupData; }
    public synchronized List<BaseEventId> getEvents() { return List.copyOf(events); }
    private synchronized <T extends BaseEventId> T register(T event) { events.add(event); return event; }
    public void validateEventId$intellij_platform_statistics(String name) {
        if (getEvents().stream().noneMatch(event -> event.getEventId().equals(name)))
            throw new IllegalArgumentException("Unregistered event " + name);
    }
    public EventId registerEvent(String name) {
        return registerEvent(name, (String) null);
    }
    public EventId registerEvent(String name, String description) {
        return register(new EventId(this, name, description));
    }
    public static EventId registerEvent$default(EventLogGroup group, String name, String description, int mask, Object marker) {
        return group.registerEvent(name, (mask & 2) != 0 ? null : description);
    }
    public <T1> EventId1<T1> registerEvent(String name, EventField<T1> field1) {
        return registerEvent(name, field1, (String) null);
    }
    public <T1> EventId1<T1> registerEvent(String name, EventField<T1> field1, String description) {
        return register(new EventId1<>(this, name, description, field1));
    }
    public static <T1> EventId1<T1> registerEvent$default(EventLogGroup group, String name, EventField<T1> field1, String description, int mask, Object marker) {
        return group.registerEvent(name, field1, (mask & 4) != 0 ? null : description);
    }
    public <T1, T2> EventId2<T1, T2> registerEvent(String name, EventField<T1> field1, EventField<T2> field2) {
        return registerEvent(name, field1, field2, (String) null);
    }
    public <T1, T2> EventId2<T1, T2> registerEvent(String name, EventField<T1> field1, EventField<T2> field2, String description) {
        return register(new EventId2<>(this, name, description, field1, field2));
    }
    public static <T1, T2> EventId2<T1, T2> registerEvent$default(EventLogGroup group, String name, EventField<T1> field1, EventField<T2> field2, String description, int mask, Object marker) {
        return group.registerEvent(name, field1, field2, (mask & 8) != 0 ? null : description);
    }
    public <T1, T2, T3> EventId3<T1, T2, T3> registerEvent(String name, EventField<T1> field1, EventField<T2> field2, EventField<T3> field3) {
        return registerEvent(name, field1, field2, field3, (String) null);
    }
    public <T1, T2, T3> EventId3<T1, T2, T3> registerEvent(String name, EventField<T1> field1, EventField<T2> field2, EventField<T3> field3, String description) {
        return register(new EventId3<>(this, name, description, field1, field2, field3));
    }
    public static <T1, T2, T3> EventId3<T1, T2, T3> registerEvent$default(EventLogGroup group, String name, EventField<T1> field1, EventField<T2> field2, EventField<T3> field3, String description, int mask, Object marker) {
        return group.registerEvent(name, field1, field2, field3, (mask & 16) != 0 ? null : description);
    }
    public VarargEventId registerVarargEvent(String name, EventField<?>... fields) { return registerVarargEvent(name, null, fields); }
    public VarargEventId registerVarargEvent(String name, String description, EventField<?>... fields) {
        return register(new VarargEventId(this, name, description, fields));
    }
    public static IdeActivityDefinition registerIdeActivity$default(
            EventLogGroup group, String name, EventField<?>[] start, EventField<?>[] end,
            IdeActivityDefinition parent, boolean hasDuration, int mask, Object marker) {
        return new IdeActivityDefinition();
    }
    @Override public String toString() { return id + " v" + version; }
}

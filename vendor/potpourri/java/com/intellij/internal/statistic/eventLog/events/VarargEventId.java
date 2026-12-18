package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.beans.MetricEvent;
import com.intellij.internal.statistic.eventLog.*;
import com.intellij.openapi.project.Project;
import java.util.*;

public final class VarargEventId extends BaseEventId {
    private final List<EventField<?>> fields;
    public VarargEventId(EventLogGroup group, String name, String description, EventField<?>... fields) {
        super(group.getId(), name, description, group.getRecorder());
        this.fields = List.of(fields);
    }
    public VarargEventId() { this(new EventLogGroup("activity", 1), "stage", null); }
    @Override public List<EventField<?>> getFields() { return fields; }
    public MetricEvent metric(EventPair<?>... pairs) { return metric(List.of(pairs)); }
    public MetricEvent metric(List<? extends EventPair<?>> pairs) {
        var data = new FeatureUsageData(getRecorder());
        for (var pair : pairs) {
            if (!fields.contains(pair.getField())) throw new IllegalArgumentException("Unregistered event field");
            pair.addData(data);
        }
        return new MetricEvent(getEventId(), data);
    }
    // Logging is disabled. Never run suppliers or retain project or event data.
    public void log(EventPair<?>... pairs) {}
    public void log(List<? extends EventPair<?>> pairs) {}
    public void log(Project project, EventPair<?>... pairs) {}
    public void log(Project project, List<? extends EventPair<?>> pairs) {}
    public void log(Project project, java.util.function.Consumer<List<EventPair<?>>> supplier) {}
    public void logState(Project project, List<? extends EventPair<?>> pairs) {}
}

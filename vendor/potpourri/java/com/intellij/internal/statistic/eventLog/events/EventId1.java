package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.beans.MetricEvent;
import com.intellij.internal.statistic.eventLog.*;
import com.intellij.openapi.project.Project;
import java.util.List;

public final class EventId1<T1> extends BaseEventId {
    private final EventField<T1> field1;
    public EventId1(EventLogGroup group, String name, String description, EventField<T1> field1) {
        super(group.getId(), name, description, group.getRecorder());
        this.field1 = field1;
    }
    @Override public List<EventField<?>> getFields() { return List.of(field1); }
    public MetricEvent metric(T1 value1) {
        var data = new FeatureUsageData(getRecorder());
        field1.addData(data, value1);
        return new MetricEvent(getEventId(), data);
    }
    public void log(T1 value1) { /* No telemetry sink in the bridge. */ }
    public void log(Project project, T1 value1) { /* No telemetry sink in the bridge. */ }
}

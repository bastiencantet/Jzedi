package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.beans.MetricEvent;
import com.intellij.internal.statistic.eventLog.*;
import com.intellij.openapi.project.Project;
import java.util.List;

public final class EventId3<T1, T2, T3> extends BaseEventId {
    private final EventField<T1> field1;
    private final EventField<T2> field2;
    private final EventField<T3> field3;
    public EventId3(EventLogGroup group, String name, String description, EventField<T1> field1, EventField<T2> field2, EventField<T3> field3) {
        super(group.getId(), name, description, group.getRecorder());
        this.field1 = field1;
        this.field2 = field2;
        this.field3 = field3;
    }
    @Override public List<EventField<?>> getFields() { return List.of(field1, field2, field3); }
    public MetricEvent metric(T1 value1, T2 value2, T3 value3) {
        var data = new FeatureUsageData(getRecorder());
        field1.addData(data, value1);
        field2.addData(data, value2);
        field3.addData(data, value3);
        return new MetricEvent(getEventId(), data);
    }
    public void log(T1 value1, T2 value2, T3 value3) { /* No telemetry sink in the bridge. */ }
    public void log(Project project, T1 value1, T2 value2, T3 value3) { /* No telemetry sink in the bridge. */ }
}

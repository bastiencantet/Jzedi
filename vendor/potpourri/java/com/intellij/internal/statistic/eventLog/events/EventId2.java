package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.beans.MetricEvent;
import com.intellij.internal.statistic.eventLog.*;
import com.intellij.openapi.project.Project;
import java.util.List;

public final class EventId2<T1, T2> extends BaseEventId {
    private final EventField<T1> field1;
    private final EventField<T2> field2;
    public EventId2(EventLogGroup group, String name, String description, EventField<T1> field1, EventField<T2> field2) {
        super(group.getId(), name, description, group.getRecorder());
        this.field1 = field1;
        this.field2 = field2;
    }
    @Override public List<EventField<?>> getFields() { return List.of(field1, field2); }
    public MetricEvent metric(T1 value1, T2 value2) {
        var data = new FeatureUsageData(getRecorder());
        field1.addData(data, value1);
        field2.addData(data, value2);
        return new MetricEvent(getEventId(), data);
    }
    public void log(T1 value1, T2 value2) { /* No telemetry sink in the bridge. */ }
    public void log(Project project, T1 value1, T2 value2) { /* No telemetry sink in the bridge. */ }
}

package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.beans.MetricEvent;
import com.intellij.internal.statistic.eventLog.*;
import com.intellij.openapi.project.Project;
import java.util.List;

public final class EventId extends BaseEventId {

    public EventId(EventLogGroup group, String name, String description) {
        super(group.getId(), name, description, group.getRecorder());

    }
    @Override public List<EventField<?>> getFields() { return List.of(); }
    public MetricEvent metric() {
        var data = new FeatureUsageData(getRecorder());

        return new MetricEvent(getEventId(), data);
    }
    public void log() { /* No telemetry sink in the bridge. */ }
    public void log(Project project) { /* No telemetry sink in the bridge. */ }
}

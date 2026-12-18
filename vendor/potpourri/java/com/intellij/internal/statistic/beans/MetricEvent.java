package com.intellij.internal.statistic.beans;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.Objects;

public final class MetricEvent {
    private final String id;
    private final FeatureUsageData data;
    public MetricEvent(String id) { this(id, null); }
    public MetricEvent(String id, FeatureUsageData data) { this(id, data, "FUS"); }
    public MetricEvent(String id, FeatureUsageData data, String recorder) {
        this.id = id;
        this.data = data == null ? new FeatureUsageData(recorder) : data.copy();
    }
    public MetricEvent(String id, FeatureUsageData data, int mask, DefaultConstructorMarker marker) {
        this(id, (mask & 2) != 0 ? null : data);
    }
    public MetricEvent(String id, FeatureUsageData data, String recorder, int mask, DefaultConstructorMarker marker) {
        this(id, (mask & 2) != 0 ? null : data, (mask & 4) != 0 ? "FUS" : recorder);
    }
    public String getEventId() { return id; }
    public FeatureUsageData getData() { return data.copy(); }
    @Override public boolean equals(Object other) { return other instanceof MetricEvent m && id.equals(m.id) && data.equals(m.data); }
    @Override public int hashCode() { return Objects.hash(id, data); }
    @Override public String toString() { return id + " " + data; }
}

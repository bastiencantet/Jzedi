package com.intellij.internal.statistic.eventLog;

import java.util.*;

/** In-memory metric values. No upload, project metadata or disk persistence. */
public final class FeatureUsageData {
    private final String recorder;
    private final Map<String,Object> values = new LinkedHashMap<>();
    public FeatureUsageData() { this("FUS"); }
    public FeatureUsageData(String recorder) { this.recorder = recorder; }
    public String getRecorderId() { return recorder; }
    private FeatureUsageData put(String key, Object value) {
        if (value != null) values.put(key, value);
        return this;
    }
    public FeatureUsageData addData(String key, boolean value) { return put(key, value); }
    public FeatureUsageData addData(String key, int value) { return put(key, value); }
    public FeatureUsageData addData(String key, long value) { return put(key, value); }
    public FeatureUsageData addData(String key, float value) { return put(key, value); }
    public FeatureUsageData addData(String key, double value) { return put(key, value); }
    public FeatureUsageData addData(String key, String value) { return put(key, value); }
    public FeatureUsageData addData(String key, List<String> value) { return put(key, List.copyOf(value)); }
    public FeatureUsageData addCount(int value) { return addData("count", value); }
    public FeatureUsageData addEnabled(boolean value) { return addData("enabled", value); }
    public FeatureUsageData addVersionByString(String value) { return addData("version", value); }
    public FeatureUsageData addValue(Object value) { return put("value", value); }
    public FeatureUsageData addAll(FeatureUsageData other) { values.putAll(other.values); return this; }
    public FeatureUsageData merge(FeatureUsageData other, String prefix) {
        other.build().forEach((key, value) -> put(prefix + key, value));
        return this;
    }
    public FeatureUsageData copy() { return new FeatureUsageData(recorder).addAll(this); }
    public Map<String,Object> build() { return Map.copyOf(values); }
    @Override public boolean equals(Object other) { return other instanceof FeatureUsageData d && values.equals(d.values); }
    @Override public int hashCode() { return values.hashCode(); }
    @Override public String toString() { return "FeatureUsageData" + values.keySet(); }
}

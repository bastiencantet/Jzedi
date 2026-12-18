package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.List;

public final class RoundedIntEventField extends PrimitiveEventField<Integer> {
    private final String name;
    public RoundedIntEventField(String name) { this(name, null); }
    public RoundedIntEventField(String name, String description) { super(description); this.name = name; }
    public RoundedIntEventField(String name, String description, int mask, DefaultConstructorMarker marker) {
        this(name, (mask & 2) != 0 ? null : description);
    }
    @Override public String getName() { return name; }
    @Override public List<String> getValidationRule() { return List.of("{integer}"); }
    @Override public void addData(FeatureUsageData data, Integer value) {
        if (value != null) data.addData(name, (int) bucket(value));
    }
    public String component1() { return name; }
    public String component2() { return getDescription(); }
    public RoundedIntEventField copy(String name, String description) { return new RoundedIntEventField(name, description); }
    public static RoundedIntEventField copy$default(RoundedIntEventField source, String name, String description, int mask, Object unused) {
        return source.copy((mask & 1) != 0 ? source.name : name, (mask & 2) != 0 ? source.getDescription() : description);
    }
}

package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.List;

public final class DoubleEventField extends PrimitiveEventField<Double> {
    private final String name;
    public DoubleEventField(String name) { this(name, null); }
    public DoubleEventField(String name, String description) { super(description); this.name = name; }
    public DoubleEventField(String name, String description, int mask, DefaultConstructorMarker marker) {
        this(name, (mask & 2) != 0 ? null : description);
    }
    @Override public String getName() { return name; }
    @Override public List<String> getValidationRule() { return List.of("{float}"); }
    @Override public void addData(FeatureUsageData data, Double value) {
        if (value != null) data.addData(name, value);
    }
    public String component1() { return name; }
    public String component2() { return getDescription(); }
    public DoubleEventField copy(String name, String description) { return new DoubleEventField(name, description); }
    public static DoubleEventField copy$default(DoubleEventField source, String name, String description, int mask, Object unused) {
        return source.copy((mask & 1) != 0 ? source.name : name, (mask & 2) != 0 ? source.getDescription() : description);
    }
}

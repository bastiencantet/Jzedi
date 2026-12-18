package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.List;

public final class FloatEventField extends PrimitiveEventField<Float> {
    private final String name;
    public FloatEventField(String name) { this(name, null); }
    public FloatEventField(String name, String description) { super(description); this.name = name; }
    public FloatEventField(String name, String description, int mask, DefaultConstructorMarker marker) {
        this(name, (mask & 2) != 0 ? null : description);
    }
    @Override public String getName() { return name; }
    @Override public List<String> getValidationRule() { return List.of("{float}"); }
    @Override public void addData(FeatureUsageData data, Float value) {
        if (value != null) data.addData(name, value);
    }
    public String component1() { return name; }
    public String component2() { return getDescription(); }
    public FloatEventField copy(String name, String description) { return new FloatEventField(name, description); }
    public static FloatEventField copy$default(FloatEventField source, String name, String description, int mask, Object unused) {
        return source.copy((mask & 1) != 0 ? source.name : name, (mask & 2) != 0 ? source.getDescription() : description);
    }
}

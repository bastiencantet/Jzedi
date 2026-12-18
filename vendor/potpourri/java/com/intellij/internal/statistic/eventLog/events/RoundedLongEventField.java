package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.List;

public final class RoundedLongEventField extends PrimitiveEventField<Long> {
    private final String name;
    public RoundedLongEventField(String name) { this(name, null); }
    public RoundedLongEventField(String name, String description) { super(description); this.name = name; }
    public RoundedLongEventField(String name, String description, int mask, DefaultConstructorMarker marker) {
        this(name, (mask & 2) != 0 ? null : description);
    }
    @Override public String getName() { return name; }
    @Override public List<String> getValidationRule() { return List.of("{integer}"); }
    @Override public void addData(FeatureUsageData data, Long value) {
        if (value != null) data.addData(name, bucket(value));
    }
    public String component1() { return name; }
    public String component2() { return getDescription(); }
    public RoundedLongEventField copy(String name, String description) { return new RoundedLongEventField(name, description); }
    public static RoundedLongEventField copy$default(RoundedLongEventField source, String name, String description, int mask, Object unused) {
        return source.copy((mask & 1) != 0 ? source.name : name, (mask & 2) != 0 ? source.getDescription() : description);
    }
}

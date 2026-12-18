package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.List;

public final class BooleanEventField extends PrimitiveEventField<Boolean> {
    private final String name;
    public BooleanEventField(String name) { this(name, null); }
    public BooleanEventField(String name, String description) { super(description); this.name = name; }
    public BooleanEventField(String name, String description, int mask, DefaultConstructorMarker marker) {
        this(name, (mask & 2) != 0 ? null : description);
    }
    @Override public String getName() { return name; }
    @Override public List<String> getValidationRule() { return List.of("{boolean}"); }
    @Override public void addData(FeatureUsageData data, Boolean value) {
        if (value != null) data.addData(name, value);
    }
    public String component1() { return name; }
    public String component2() { return getDescription(); }
    public BooleanEventField copy(String name, String description) { return new BooleanEventField(name, description); }
    public static BooleanEventField copy$default(BooleanEventField source, String name, String description, int mask, Object unused) {
        return source.copy((mask & 1) != 0 ? source.name : name, (mask & 2) != 0 ? source.getDescription() : description);
    }
}

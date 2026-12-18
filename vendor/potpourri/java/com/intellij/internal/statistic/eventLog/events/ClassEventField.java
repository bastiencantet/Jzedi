package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.List;

public final class ClassEventField extends PrimitiveEventField<Class<?>> {
    private final String name;
    public ClassEventField(String name) { this(name, null); }
    public ClassEventField(String name, String description) { super(description); this.name = name; }
    public ClassEventField(String name, String description, int mask, DefaultConstructorMarker marker) {
        this(name, (mask & 2) != 0 ? null : description);
    }
    @Override public String getName() { return name; }
    @Override public List<String> getValidationRule() { return List.of("{class}"); }
    @Override public void addData(FeatureUsageData data, Class<?> value) {
        if (value != null) data.addData(name, value.getName());
    }
    public String component1() { return name; }
    public String component2() { return getDescription(); }
    public ClassEventField copy(String name, String description) { return new ClassEventField(name, description); }
    public static ClassEventField copy$default(ClassEventField source, String name, String description, int mask, Object unused) {
        return source.copy((mask & 1) != 0 ? source.name : name, (mask & 2) != 0 ? source.getDescription() : description);
    }
}

package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.*;

public final class EnumEventField<T extends Enum<?>> extends PrimitiveEventField<T> {
    private final String name;
    private final Class<T> type;
    private final Function1<? super T,String> transform;
    public EnumEventField(String name, Class<T> type, String description, Function1<? super T,String> transform) {
        super(description);
        this.name = name;
        this.type = type;
        this.transform = transform == null ? Enum::name : transform;
    }
    public EnumEventField(String name, Class<T> type, Function1<? super T,String> transform) { this(name, type, null, transform); }
    public EnumEventField(String name, Class<T> type, String description, Function1<? super T,String> transform,
                          int mask, DefaultConstructorMarker marker) {
        this(name, type, (mask & 4) == 0 ? description : null, (mask & 8) == 0 ? transform : null);
    }
    @Override public String getName() { return name; }
    @Override public List<String> getValidationRule() { return Arrays.stream(type.getEnumConstants()).map(transform::invoke).toList(); }
    @Override public void addData(FeatureUsageData data, T value) { if (value != null) data.addData(name, transform.invoke(value)); }
}

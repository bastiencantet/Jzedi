package com.intellij.internal.statistic.eventLog.events;

import kotlin.jvm.internal.DefaultConstructorMarker;
import java.util.List;

public abstract class PrimitiveEventField<T> extends EventField<T> {
    private final String description;
    public PrimitiveEventField() { this(null); }
    public PrimitiveEventField(String description) { this.description = description; }
    public PrimitiveEventField(String description, int mask, DefaultConstructorMarker marker) {
        this((mask & 1) != 0 ? null : description);
    }
    @Override public String getDescription() { return description; }
    public abstract List<String> getValidationRule();
    protected static long bucket(long value) {
        if (value == Long.MIN_VALUE) return value;
        long n = Math.abs(value);
        long upper = n < 2 ? n : Long.highestOneBit(n - 1) << 1;
        if (upper < 0) upper = Long.MAX_VALUE;
        return value < 0 ? -upper : upper;
    }
}

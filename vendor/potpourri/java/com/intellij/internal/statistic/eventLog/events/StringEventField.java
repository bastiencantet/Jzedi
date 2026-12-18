package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import java.util.List;
import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class StringEventField extends PrimitiveEventField<String> {
    private final String name;
    public StringEventField(String name) { this(name, null); }
    protected StringEventField(String name, String description) { super(description); this.name = name; }
    @Override public String getName() { return name; }
    @Override public void addData(FeatureUsageData data, String value) { data.addData(name, value); }
    public static final class ValidatedByAllowedValues extends StringEventField {
        private final List<String> values;
        public ValidatedByAllowedValues(String name, List<String> values) { this(name, values, null); }
        public ValidatedByAllowedValues(String name, List<String> values, String description) {
            super(name, description);
            this.values = List.copyOf(values);
        }
        public ValidatedByAllowedValues(String name, List<String> values, String description, int mask, DefaultConstructorMarker marker) {
            this(name, values, (mask & 4) == 0 ? description : null);
        }
        @Override public List<String> getValidationRule() { return values; }
    }
}

package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import java.util.List;
import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class StringListEventField extends ListEventField<String> {
    private final String name;
    public StringListEventField(String name) { this.name = name; }
    @Override public String getName() { return name; }
    @Override public void addData(FeatureUsageData data, List<String> values) { data.addData(name, values); }
    public static final class ValidatedByAllowedValues extends StringListEventField {
        private final List<String> values;
        private final String description;
        public ValidatedByAllowedValues(String name, List<String> values, String description) {
            super(name);
            this.values = List.copyOf(values);
            this.description = description;
        }
        public ValidatedByAllowedValues(String name, List<String> values, String description,
                                       int mask, DefaultConstructorMarker marker) {
            this(name, values, (mask & 4) == 0 ? description : null);
        }
        @Override public List<String> getValidationRule() { return values; }
        @Override public String getDescription() { return description; }
    }
}

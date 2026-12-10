package com.intellij.internal.statistic.eventLog.events;

import java.util.List;
import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class StringListEventField extends EventField<List<String>> {
    public static final class ValidatedByAllowedValues extends StringListEventField {
        public ValidatedByAllowedValues(String name, List<String> values, String description,
                                       int mask, DefaultConstructorMarker marker) {}
    }
}

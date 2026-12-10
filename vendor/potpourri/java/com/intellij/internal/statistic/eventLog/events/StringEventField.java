package com.intellij.internal.statistic.eventLog.events;

import java.util.List;

public abstract class StringEventField extends EventField<String> {
    public static final class ValidatedByAllowedValues extends StringEventField {
        public ValidatedByAllowedValues(String name, List<String> values) {}
    }
}

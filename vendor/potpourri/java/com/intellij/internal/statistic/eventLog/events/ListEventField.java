package com.intellij.internal.statistic.eventLog.events;

import java.util.List;

public abstract class ListEventField<T> extends EventField<List<T>> {
    public abstract List<String> getValidationRule();
}

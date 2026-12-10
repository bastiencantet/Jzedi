package com.intellij.internal.statistic;

import com.intellij.internal.statistic.eventLog.events.EventField;
import com.intellij.internal.statistic.eventLog.events.VarargEventId;

public final class IdeActivityDefinition {
    public VarargEventId registerStage(String name, EventField<?>[] fields) { return new VarargEventId(); }
}

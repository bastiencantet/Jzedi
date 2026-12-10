package com.intellij.internal.statistic.service.fus.collectors;

import com.intellij.internal.statistic.eventLog.EventLogGroup;

public abstract class CounterUsagesCollector {
    public abstract EventLogGroup getGroup();
}

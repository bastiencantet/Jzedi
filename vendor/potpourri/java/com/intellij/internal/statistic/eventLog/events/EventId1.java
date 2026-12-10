package com.intellij.internal.statistic.eventLog.events;

import com.intellij.openapi.project.Project;

public final class EventId1<T> {
    public void log(T value) {}
    public void log(Project project, T value) {}
}

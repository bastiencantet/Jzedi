package com.intellij.spellchecker.statistics;

import com.intellij.internal.statistic.eventLog.EventLogGroup;
import com.intellij.internal.statistic.eventLog.events.EventId;
import com.intellij.internal.statistic.service.fus.collectors.CounterUsagesCollector;
import com.intellij.openapi.project.Project;
import java.util.Objects;

public final class SpellcheckerActionStatistics extends CounterUsagesCollector {
    public static final SpellcheckerActionStatistics INSTANCE = new SpellcheckerActionStatistics();

    private static final EventLogGroup GROUP = new EventLogGroup("spellchecker.events", 4);
    private static final EventId ADD = EventLogGroup.registerEvent$default(GROUP, "add.to.accepted.words.ui", null, 2, null);
    private static final EventId REMOVE = EventLogGroup.registerEvent$default(GROUP, "remove.from.accepted.words.ui", null, 2, null);

    private SpellcheckerActionStatistics() {}

    @Override public EventLogGroup getGroup() { return GROUP; }

    public static void addWordToAcceptedWords(Project project) { ADD.log(Objects.requireNonNull(project)); }
    public static void removeWordFromAcceptedWords(Project project) { REMOVE.log(Objects.requireNonNull(project)); }
}

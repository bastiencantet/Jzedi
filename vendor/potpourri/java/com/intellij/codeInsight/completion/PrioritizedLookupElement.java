package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementDecorator;
import com.intellij.openapi.util.ClassConditionKey;

public final class PrioritizedLookupElement<T extends LookupElement> extends LookupElementDecorator<T>
        implements TransparentForInsertHandling {
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static final ClassConditionKey<PrioritizedLookupElement<?>> CLASS_CONDITION_KEY =
            (ClassConditionKey) ClassConditionKey.create(PrioritizedLookupElement.class);

    private final double priority;
    private final int proximity;
    private final int grouping;

    private PrioritizedLookupElement(T delegate, double priority, int proximity, int grouping) {
        super(delegate);
        this.priority = priority;
        this.proximity = proximity;
        this.grouping = grouping;
    }

    public double getPriority() { return priority; }
    public int getGrouping() { return grouping; }
    public int getExplicitProximity() { return proximity; }

    public static LookupElement withPriority(LookupElement element, double priority) {
        var previous = element.as(CLASS_CONDITION_KEY);
        return new PrioritizedLookupElement<>(unwrap(element, previous), priority,
                previous == null ? 0 : previous.proximity, previous == null ? 0 : previous.grouping);
    }
    public static LookupElement withGrouping(LookupElement element, int grouping) {
        var previous = element.as(CLASS_CONDITION_KEY);
        return new PrioritizedLookupElement<>(unwrap(element, previous), previous == null ? 0 : previous.priority,
                previous == null ? 0 : previous.proximity, grouping);
    }
    public static LookupElement withExplicitProximity(LookupElement element, int proximity) {
        var previous = element.as(CLASS_CONDITION_KEY);
        return new PrioritizedLookupElement<>(unwrap(element, previous), previous == null ? 0 : previous.priority,
                proximity, previous == null ? 0 : previous.grouping);
    }

    private static LookupElement unwrap(LookupElement element, PrioritizedLookupElement<?> wrapper) {
        return element == wrapper ? wrapper.getDelegate() : element;
    }
}

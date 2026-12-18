package com.intellij.patterns;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class ElementPatternCondition<T> {
    private final InitialPatternCondition<T> initial;
    private final List<PatternCondition<? super T>> conditions;

    public ElementPatternCondition(InitialPatternCondition<T> initial) {
        this(initial, List.of());
    }

    private ElementPatternCondition(InitialPatternCondition<T> initial, List<PatternCondition<? super T>> conditions) {
        this.initial = Objects.requireNonNull(initial);
        this.conditions = conditions;
    }

    public List<PatternCondition<? super T>> getConditions() { return conditions; }

    public InitialPatternCondition<T> getInitialCondition() { return initial; }

    public ElementPatternCondition<T> append(PatternCondition<? super T> condition) {
        var copy = new ArrayList<>(conditions);
        copy.add(condition);
        return new ElementPatternCondition<>(initial, List.copyOf(copy));
    }

    public void append(StringBuilder output, String indent) {
        initial.append(output, indent);
        for (var condition : conditions) {
            output.append('.');
            condition.append(output, "");
        }
    }

    @Override public String toString() {
        var result = new StringBuilder();
        append(result, "");
        return result.toString();
    }
}

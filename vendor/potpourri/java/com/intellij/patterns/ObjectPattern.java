package com.intellij.patterns;

import com.intellij.openapi.util.Key;
import com.intellij.util.ProcessingContext;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.function.BiPredicate;

public abstract class ObjectPattern<T, Self extends ObjectPattern<T, Self>>
        implements Cloneable, ElementPattern<T> {
    private ElementPatternCondition<T> condition;

    protected ObjectPattern(InitialPatternCondition<T> condition) {
        this.condition = new ElementPatternCondition<>(condition);
    }

    protected ObjectPattern(Class<T> type) { this(new InitialPatternCondition<>(type) {}); }

    @Override public final boolean accepts(Object value) { return accepts(value, new ProcessingContext()); }

    @Override public boolean accepts(Object value, ProcessingContext context) {
        var initial = condition.getInitialCondition();
        if (!initial.accepts(value, context)) return false;
        if (condition.getConditions().isEmpty()) return true;
        if (value == null) return false;
        @SuppressWarnings("unchecked")
        T typed = (T) value;
        for (var check : condition.getConditions()) {
            if (!check.accepts(typed, context)) return false;
        }
        return true;
    }

    @Override public final ElementPatternCondition<T> getCondition() { return condition; }

    public Self with(PatternCondition<? super T> check) { return copyWith(condition.append(check)); }

    public Self without(PatternCondition<? super T> check) {
        return where(check.getDebugMethodName(), (value, context) -> !check.accepts(value, context));
    }

    protected final Self where(String name, BiPredicate<T, ProcessingContext> check) {
        return with(PatternCondition.testing(name, check));
    }

    @SuppressWarnings("unchecked")
    private Self copyWith(ElementPatternCondition<T> updated) {
        try {
            var copy = (ObjectPattern<T, Self>) super.clone();
            copy.condition = updated;
            return (Self) copy;
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }

    public Self and(ElementPattern<?> other) { return where("and", other::accepts); }
    public Self andNot(ElementPattern<?> other) { return where("andNot", (value, context) -> !other.accepts(value, context)); }

    public Self andOr(ElementPattern<?>... alternatives) {
        var patterns = alternatives.clone();
        return where("andOr", (value, context) -> {
            for (var pattern : patterns) {
                if (pattern.accepts(value, context)) return true;
            }
            return false;
        });
    }

    public Self equalTo(T expected) { return where("equalTo", (value, context) -> Objects.equals(expected, value)); }

    @SuppressWarnings("unchecked")
    public Self oneOf(T... choices) { return oneOf(Arrays.asList(choices)); }

    public Self oneOf(Collection<T> choices) {
        var accepted = new HashSet<>(choices);
        return where("oneOf", (value, context) -> accepted.contains(value));
    }

    public Self isNull() { return withNullability(true); }
    public Self notNull() { return withNullability(false); }

    @SuppressWarnings("unchecked")
    private Self withNullability(boolean allowOnlyNull) {
        var initial = new InitialPatternCondition<T>((Class<T>) Object.class) {
            @Override public boolean accepts(Object value, ProcessingContext context) {
                return allowOnlyNull == (value == null);
            }
        };
        return copyWith(new ElementPatternCondition<>(initial));
    }

    public Self save(Key<? super T> key) {
        return where("save", (value, context) -> {
            context.put(key, value);
            return true;
        });
    }

    public Self save(String key) {
        return where("save", (value, context) -> {
            context.put(key, value);
            return true;
        });
    }

    @Override public String toString() { return condition.toString(); }

    public static class Capture<T> extends ObjectPattern<T, Capture<T>> {
        public Capture(Class<T> type) { super(type); }
        public Capture(InitialPatternCondition<T> condition) { super(condition); }
    }
}

package com.intellij.patterns;

import java.util.Arrays;

public abstract class TreeElementPattern<P, T extends P, Self extends TreeElementPattern<P, T, Self>>
        extends ObjectPattern<T, Self> {
    protected TreeElementPattern(InitialPatternCondition<T> condition) { super(condition); }
    protected TreeElementPattern(Class<T> type) { super(type); }

    protected abstract P getParent(P element);
    protected abstract P[] getChildren(P element);

    @SafeVarargs
    public final Self withParents(Class<? extends P>... types) {
        var parents = types.clone();
        return where("withParents", (value, context) -> {
            P current = value;
            for (var type : parents) {
                current = getParent(current);
                if (!type.isInstance(current)) return false;
            }
            return true;
        });
    }

    public Self withParent(Class<? extends P> type) { return withSuperParent(1, type); }
    public Self withParent(ElementPattern<? extends P> pattern) { return withSuperParent(1, pattern); }

    public Self withSuperParent(int level, Class<? extends P> type) {
        return withSuperParent(level, StandardPatterns.instanceOf(type));
    }

    public Self withSuperParent(int level, ElementPattern<? extends P> pattern) {
        return where("withSuperParent", (value, context) -> {
            P parent = value;
            for (int i = 0; i < level && parent != null; i++) parent = getParent(parent);
            return pattern.accepts(parent, context);
        });
    }

    public Self inside(Class<? extends P> type) { return inside(StandardPatterns.instanceOf(type)); }
    public Self inside(ElementPattern<? extends P> pattern) { return inside(true, pattern); }

    public Self inside(boolean strict, ElementPattern<? extends P> pattern) {
        return where("inside", (value, context) -> {
            for (P parent = strict ? getParent(value) : value; parent != null; parent = getParent(parent)) {
                if (pattern.accepts(parent, context)) return true;
            }
            return false;
        });
    }

    public Self withChild(ElementPattern<? extends P> pattern) {
        return where("withChild", (value, context) -> {
            for (P child : getChildren(value)) {
                if (pattern.accepts(child, context)) return true;
            }
            return false;
        });
    }

    public Self withFirstChild(ElementPattern<? extends P> pattern) {
        return where("withFirstChild", (value, context) -> {
            var children = getChildren(value);
            return children.length > 0 && pattern.accepts(children[0], context);
        });
    }

    public Self withLastChild(ElementPattern<? extends P> pattern) {
        return where("withLastChild", (value, context) -> {
            var children = getChildren(value);
            return children.length > 0 && pattern.accepts(children[children.length - 1], context);
        });
    }

    public Self withChildren(ElementPattern<java.util.Collection<P>> pattern) {
        return where("withChildren", (value, context) -> pattern.accepts(Arrays.asList(getChildren(value)), context));
    }
}

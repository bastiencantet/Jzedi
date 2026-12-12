package com.intellij.ui.layout;

import javax.swing.AbstractButton;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public final class ComponentPredicateKt {
    private ComponentPredicateKt() {}

    public static ComponentPredicate getSelected(AbstractButton button) {
        return new ComponentPredicate() {
            @Override public Boolean invoke() { return button.isSelected(); }
            @Override public void addListener(Function1<? super Boolean, Unit> listener) {
                button.addItemListener(event -> listener.invoke(invoke()));
            }
        };
    }

    public static ComponentPredicate and(ComponentPredicate first, ComponentPredicate second) {
        return combine(first, second, true);
    }

    public static ComponentPredicate or(ComponentPredicate first, ComponentPredicate second) {
        return combine(first, second, false);
    }

    private static ComponentPredicate combine(ComponentPredicate first, ComponentPredicate second, boolean and) {
        return new ComponentPredicate() {
            @Override public Boolean invoke() {
                return and ? first.invoke() && second.invoke() : first.invoke() || second.invoke();
            }
            @Override public void addListener(Function1<? super Boolean, Unit> listener) {
                Function1<Boolean, Unit> recheck = ignored -> listener.invoke(invoke());
                first.addListener(recheck);
                second.addListener(recheck);
            }
        };
    }

    public static ComponentPredicate not(ComponentPredicate predicate) {
        return new ComponentPredicate() {
            @Override public Boolean invoke() { return !predicate.invoke(); }
            @Override public void addListener(Function1<? super Boolean, Unit> listener) {
                predicate.addListener(value -> listener.invoke(!value));
            }
        };
    }
}

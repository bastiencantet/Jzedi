package com.intellij.ui.layout;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.observable.properties.ObservableProperty;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public abstract class ComponentPredicate implements Function0<Boolean> {
    public static final Companion Companion = new Companion();
    private static final ComponentPredicate TRUE = constant(true);
    private static final ComponentPredicate FALSE = constant(false);

    public abstract void addListener(Function1<? super Boolean, Unit> listener);

    private static ComponentPredicate constant(boolean value) {
        return new ComponentPredicate() {
            @Override public Boolean invoke() { return value; }
            @Override public void addListener(Function1<? super Boolean, Unit> listener) {}
        };
    }

    public static final class Companion {
        public ComponentPredicate getTRUE() { return TRUE; }
        public ComponentPredicate getFALSE() { return FALSE; }
        public ComponentPredicate fromValue(boolean value) { return value ? TRUE : FALSE; }
        public ComponentPredicate fromObservableProperty(ObservableProperty<Boolean> property, Disposable parent) {
            return new ComponentPredicate() {
                @Override public Boolean invoke() { return Boolean.TRUE.equals(property.get()); }
                @Override public void addListener(Function1<? super Boolean, Unit> listener) {
                    property.afterChange(parent, listener);
                }
            };
        }
        public static ComponentPredicate fromObservableProperty$default(Companion companion,
                ObservableProperty<Boolean> property, Disposable parent, int mask, Object marker) {
            return companion.fromObservableProperty(property, (mask & 2) != 0 ? null : parent);
        }
    }
}

package com.intellij.openapi.observable.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.observable.properties.ObservableProperty;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public final class PropertyOperationUtil {
    private PropertyOperationUtil() {}

    public static ObservableProperty<Boolean> not(ObservableProperty<Boolean> source) {
        return new ObservableProperty<>() {
            @Override public Boolean get() { return !Boolean.TRUE.equals(source.get()); }

            @Override public void afterChange(Disposable parent, Function1<? super Boolean, Unit> listener) {
                source.afterChange(parent, value -> listener.invoke(!Boolean.TRUE.equals(value)));
            }
        };
    }
}

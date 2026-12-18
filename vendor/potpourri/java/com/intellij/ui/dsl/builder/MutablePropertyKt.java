package com.intellij.ui.dsl.builder;

import java.util.Objects;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import kotlin.reflect.KMutableProperty0;

public final class MutablePropertyKt {
    private MutablePropertyKt() {}

    public static <T> MutableProperty<T> MutableProperty(Function0<? extends T> getter, Function1<? super T, Unit> setter) {
        Objects.requireNonNull(getter);
        Objects.requireNonNull(setter);
        return new MutableProperty<>() {
            @Override public T get() { return getter.invoke(); }
            @Override public void set(T value) { setter.invoke(value); }
        };
    }

    public static <T> MutableProperty<T> toMutableProperty(KMutableProperty0<T> property) {
        return MutableProperty(property::get, value -> {
            property.set(value);
            return Unit.INSTANCE;
        });
    }

    public static <T> MutableProperty<T> toNullableProperty(KMutableProperty0<T> property) {
        return toNullableProperty(toMutableProperty(property));
    }

    public static <T> MutableProperty<T> toNullableProperty(KMutableProperty0<T> property, T fallback) {
        return toNullableProperty(toMutableProperty(property), fallback);
    }

    public static <T> MutableProperty<T> toNullableProperty(MutableProperty<T> property) {
        return MutableProperty(property::get, value -> {
            property.set(Objects.requireNonNull(value));
            return Unit.INSTANCE;
        });
    }

    public static <T> MutableProperty<T> toNullableProperty(MutableProperty<T> property, T fallback) {
        return MutableProperty(property::get, value -> {
            property.set(value == null ? fallback : value);
            return Unit.INSTANCE;
        });
    }

    public static <T> MutableProperty<T> toNonNullableProperty(KMutableProperty0<T> property, T fallback) {
        return MutableProperty(() -> Objects.requireNonNullElse(property.get(), fallback), value -> {
            property.set(value);
            return Unit.INSTANCE;
        });
    }
}

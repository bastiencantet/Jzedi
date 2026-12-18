package com.intellij.ui.dsl.builder;

import java.util.Objects;
import javax.swing.JComboBox;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public final class ComboBoxKt {
    private ComboBoxKt() {}

    public static <T, C extends JComboBox<T>> Cell<C> bindItem(Cell<C> cell, MutableProperty<T> property) {
        cell.getComponent().setSelectedItem(property.get());
        return bindItem(cell, property::get, value -> {
            property.set(value);
            return Unit.INSTANCE;
        });
    }

    public static <T, C extends JComboBox<T>> Cell<C> bindItem(Cell<C> cell, kotlin.reflect.KMutableProperty0<T> property) {
        return bindItem(cell, MutablePropertyKt.toMutableProperty(property));
    }

    public static <T, C extends JComboBox<T>> Cell<C> bindItem(Cell<C> cell,
            com.intellij.openapi.observable.properties.ObservableMutableProperty<T> property) {
        return bindItem(cell, MutablePropertyKt.<T>MutableProperty(property::get, value -> {
            property.set(value);
            return Unit.INSTANCE;
        }));
    }

    public static <T, C extends JComboBox<T>> Cell<C> bindItem(Cell<C> cell, Function0<? extends T> getter,
                                                                Function1<? super T, Unit> setter) {
        var box = cell.getComponent();
        return cell.onReset(() -> {
            box.setSelectedItem(getter.invoke());
            return Unit.INSTANCE;
        }).onIsModified(() -> BuilderKt.shouldSaveBinding(cell) && !Objects.equals(box.getSelectedItem(), getter.invoke()))
                .onApply(() -> {
                    if (!BuilderKt.shouldSaveBinding(cell)) return Unit.INSTANCE;
                    @SuppressWarnings("unchecked")
                    T selected = (T)box.getSelectedItem();
                    if (!Objects.equals(selected, getter.invoke())) setter.invoke(selected);
                    return Unit.INSTANCE;
                });
    }
}

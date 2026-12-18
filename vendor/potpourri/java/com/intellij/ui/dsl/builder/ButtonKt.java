package com.intellij.ui.dsl.builder;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.observable.properties.ObservableMutableProperty;
import java.lang.ref.WeakReference;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import kotlin.reflect.KMutableProperty0;

public final class ButtonKt {
    private ButtonKt() {}

    public static <T extends AbstractButton> Cell<T> bindSelected(Cell<T> cell, MutableProperty<Boolean> property) {
        return cell.bind(AbstractButton::isSelected, (button, selected) -> {
            button.setSelected(Boolean.TRUE.equals(selected));
            return Unit.INSTANCE;
        }, property);
    }

    public static <T extends AbstractButton> Cell<T> bindSelected(
            Cell<T> cell, ObservableMutableProperty<Boolean> property) {
        T button = cell.getComponent();
        button.setSelected(Boolean.TRUE.equals(property.get()));
        button.addItemListener(event -> {
            boolean selected = button.isSelected();
            if (selected != Boolean.TRUE.equals(property.get())) property.set(selected);
        });
        var reference = new WeakReference<>(button);
        property.afterChange(value -> {
            Runnable update = () -> {
                T control = reference.get();
                if (control != null) control.setSelected(Boolean.TRUE.equals(property.get()));
            };
            if (SwingUtilities.isEventDispatchThread()) update.run();
            else ApplicationManager.getApplication().invokeLater(update);
            return Unit.INSTANCE;
        });
        return cell;
    }

    public static <T extends AbstractButton> Cell<T> bindSelected(Cell<T> cell, KMutableProperty0<Boolean> property) {
        return bindSelected(cell, property::get, selected -> {
            property.set(selected);
            return Unit.INSTANCE;
        });
    }

    public static <T extends AbstractButton> Cell<T> bindSelected(
            Cell<T> cell, Function0<Boolean> getter, Function1<? super Boolean, Unit> setter) {
        T button = cell.getComponent();
        button.setSelected(Boolean.TRUE.equals(getter.invoke()));
        cell.onReset(() -> {
            button.setSelected(Boolean.TRUE.equals(getter.invoke()));
            return Unit.INSTANCE;
        });
        cell.onApply(() -> {
            if (BuilderKt.shouldSaveBinding(cell)) setter.invoke(button.isSelected());
            return Unit.INSTANCE;
        });
        return cell.onIsModified(() -> BuilderKt.shouldSaveBinding(cell)
                && button.isSelected() != Boolean.TRUE.equals(getter.invoke()));
    }
}

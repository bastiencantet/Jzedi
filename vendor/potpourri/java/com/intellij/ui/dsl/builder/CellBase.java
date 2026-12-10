package com.intellij.ui.dsl.builder;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.observable.properties.ObservableProperty;
import java.awt.Component;
import java.lang.ref.WeakReference;
import javax.swing.SwingUtilities;
import kotlin.Unit;

public interface CellBase {
    static void bindVisibility(Component control, ObservableProperty<Boolean> condition) {
        var reference = new WeakReference<>(control);
        condition.afterChange(value -> {
            Runnable update = () -> {
                var component = reference.get();
                if (component != null) component.setVisible(Boolean.TRUE.equals(condition.get()));
            };
            if (SwingUtilities.isEventDispatchThread()) update.run();
            else ApplicationManager.getApplication().invokeLater(update);
            return Unit.INSTANCE;
        });
        control.setVisible(Boolean.TRUE.equals(condition.get()));
    }
}

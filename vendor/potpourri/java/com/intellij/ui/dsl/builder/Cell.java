package com.intellij.ui.dsl.builder;

import com.intellij.openapi.observable.properties.ObservableProperty;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.dsl.gridLayout.UnscaledGaps;
import java.lang.ref.WeakReference;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public interface Cell<T extends JComponent> {
    T getComponent();
    Cell<T> align(Align alignment);
    Cell<T> customize(UnscaledGaps gaps);
    Cell<T> gap(RightGap gap);
    Cell<T> resizableColumn();
    Cell<T> onApply(Function0<?> callback);
    Cell<T> onReset(Function0<?> callback);
    Cell<T> onIsModified(Function0<Boolean> callback);

    default Cell<T> visible(boolean visible) {
        getComponent().setVisible(visible);
        return this;
    }

    default Cell<T> visibleIf(ObservableProperty<Boolean> condition) {
        var component = new WeakReference<>(getComponent());
        condition.afterChange(value -> {
            Runnable update = () -> {
                var control = component.get();
                if (control != null) control.setVisible(Boolean.TRUE.equals(condition.get()));
            };
            if (SwingUtilities.isEventDispatchThread()) update.run();
            else ApplicationManager.getApplication().invokeLater(update);
            return Unit.INSTANCE;
        });
        return visible(Boolean.TRUE.equals(condition.get()));
    }

    default Cell<T> focused() {
        var control = getComponent();
        control.putClientProperty("potpourri.preferredFocus", Boolean.TRUE);
        if (control.isShowing()) control.requestFocusInWindow();
        return this;
    }

    default Cell<T> enabled(boolean enabled) {
        getComponent().setEnabled(enabled);
        return this;
    }

    default Cell<T> applyToComponent(Function1<? super T, ?> action) {
        action.invoke(getComponent());
        return this;
    }
}

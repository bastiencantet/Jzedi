package com.intellij.ui.dsl.builder;

import com.intellij.openapi.observable.properties.ObservableProperty;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.ui.validation.DialogValidation;
import com.intellij.ui.layout.ValidationInfoBuilder;
import com.intellij.ui.dsl.gridLayout.UnscaledGaps;
import kotlin.Unit;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;

public interface Cell<T extends JComponent> extends CellBase {
    T getComponent();

    default <V> Cell<T> bind(Function1<? super T, ? extends V> read,
                             Function2<? super T, ? super V, Unit> write, MutableProperty<V> property) {
        T component = getComponent();
        write.invoke(component, property.get());
        return onReset(() -> write.invoke(component, property.get()))
                .onIsModified(() -> BuilderKt.shouldSaveBinding(this)
                        && !java.util.Objects.equals(read.invoke(component), property.get()))
                .onApply(() -> {
                    if (BuilderKt.shouldSaveBinding(this)) {
                        V value = read.invoke(component);
                        if (!java.util.Objects.equals(value, property.get())) property.set(value);
                    }
                    return Unit.INSTANCE;
                });
    }
    Cell<T> align(Align alignment);
    Cell<T> customize(UnscaledGaps gaps);
    Cell<T> gap(RightGap gap);
    Cell<T> resizableColumn();
    Cell<T> onApply(Function0<?> callback);
    Cell<T> onReset(Function0<?> callback);
    Cell<T> applyIfEnabled();
    Cell<T> validationOnApply(Function2<? super ValidationInfoBuilder, ? super T, ValidationInfo> validation);
    Cell<T> validationOnInput(Function2<? super ValidationInfoBuilder, ? super T, ValidationInfo> validation);
    Cell<T> validationRequestor(Function1<? super Function0<Unit>, Unit> requestor);

    default Cell<T> validationOnApply(DialogValidation... validations) {
        for (var validation : validations) {
            java.util.Objects.requireNonNull(validation);
            validationOnApply((builder, value) -> validation.validate());
        }
        return this;
    }

    @SuppressWarnings("unchecked")
    default Cell<T> validationOnApply(DialogValidation.WithParameter<? super T>... validations) {
        T value = getComponent();
        for (var validation : validations) validationOnApply(validation.curry(value));
        return this;
    }

    default Cell<T> addValidationRule(String message, Function1<? super T, Boolean> rule) {
        return validationOnApply((builder, value) -> Boolean.TRUE.equals(rule.invoke(value)) ? null : builder.error(message));
    }
    Cell<T> onIsModified(Function0<Boolean> callback);
    Cell<T> label(String text, LabelPosition position);
    Cell<T> comment(String text, int maxLineLength, HyperlinkEventAction action);

    static <T extends JComponent> Cell<T> comment$default(Cell<T> cell, String text, int maxLineLength,
                                                        HyperlinkEventAction action, int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        return cell.comment(text, (mask & 2) != 0 ? 70 : maxLineLength, (mask & 4) != 0 ? null : action);
    }

    static <T extends JComponent> Cell<T> label$default(Cell<T> cell, String text, LabelPosition position,
                                                       int mask, Object marker) {
        return cell.label(text, (mask & 2) != 0 ? LabelPosition.LEFT : position);
    }

    default Cell<T> visible(boolean visible) {
        getComponent().setVisible(visible);
        return this;
    }

    default Cell<T> visibleIf(ObservableProperty<Boolean> condition) {
        CellBase.bindVisibility(getComponent(), condition);
        return this;
    }

    default Cell<T> onChanged(Function1<? super T, ?> action) {
        T control = getComponent();
        if (control instanceof AbstractButton button) {
            button.addItemListener(event -> action.invoke(control));
        } else if (control instanceof JTextComponent text) {
            text.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent event) { action.invoke(control); }
                @Override public void removeUpdate(DocumentEvent event) { action.invoke(control); }
                @Override public void changedUpdate(DocumentEvent event) { action.invoke(control); }
            });
        }
        return this;
    }

    default Cell<T> focused() {
        var control = getComponent();
        control.putClientProperty("potpourri.preferredFocus", Boolean.TRUE);
        if (control.isShowing()) control.requestFocusInWindow();
        return this;
    }

    default Cell<T> enabledIf(com.intellij.ui.layout.ComponentPredicate condition) {
        CellBase.bindCondition(getComponent(), condition, JComponent::setEnabled);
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

package com.intellij.ui.dsl.builder;

import com.intellij.openapi.ui.DialogPanel;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.layout.ValidationInfoBuilder;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.InputVerifier;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.text.JTextComponent;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import kotlin.ranges.IntRange;
import kotlin.reflect.KMutableProperty0;

public final class TextFieldKt {
    private static final Object INTEGER_RANGE = new Object();

    private TextFieldKt() {}

    public static <T extends JTextComponent> Cell<T> bindText(Cell<T> cell, MutableProperty<String> property) {
        return cell.bind(JTextComponent::getText, (field, value) -> {
            field.setText(value);
            return Unit.INSTANCE;
        }, property);
    }

    public static <T extends JTextComponent> Cell<T> bindText(Cell<T> cell, KMutableProperty0<String> property) {
        return bindText(cell, MutablePropertyKt.toMutableProperty(property));
    }

    public static <T extends JTextComponent> Cell<T> bindText(Cell<T> cell, Function0<String> getter,
                                                              Function1<? super String, Unit> setter) {
        return bindText(cell, MutablePropertyKt.MutableProperty(getter, setter));
    }

    public static <T extends JTextComponent> Cell<T> bindText(Cell<T> cell,
            com.intellij.openapi.observable.properties.ObservableMutableProperty<String> property) {
        return bindText(cell, property::get, value -> {
            property.set(value);
            return Unit.INSTANCE;
        });
    }

    public static <T extends JTextComponent> Cell<T> bindIntText(Cell<T> cell, MutableProperty<Integer> property) {
        return bindIntText(cell, property::get, value -> {
            property.set(value);
            return Unit.INSTANCE;
        });
    }

    public static <T extends JTextField> Cell<T> columns(Cell<T> cell, int count) {
        cell.getComponent().setColumns(count);
        return cell;
    }

    public static <T extends JTextField> T columns(T field, int count) {
        field.setColumns(count);
        return field;
    }

    public static <T extends JTextComponent> Cell<T> bindIntText(Cell<T> cell, KMutableProperty0<Integer> property) {
        return bindIntText(cell, property::get, value -> {
            property.set(value);
            return Unit.INSTANCE;
        });
    }

    public static <T extends JTextComponent> Cell<T> bindIntText(Cell<T> cell, Function0<Integer> getter,
                                                                Function1<? super Integer, Unit> setter) {
        T field = cell.getComponent();
        field.setText(Integer.toString(getter.invoke()));
        return cell.onReset(() -> {
            field.setText(Integer.toString(getter.invoke()));
            return Unit.INSTANCE;
        }).onIsModified(() -> {
            if (!BuilderKt.shouldSaveBinding(cell)) return false;
            try {
                return !Objects.equals(intValue(field), getter.invoke());
            } catch (DialogPanel.InvalidInput failure) {
                return true;
            }
        }).onApply(() -> {
            if (!BuilderKt.shouldSaveBinding(cell)) return Unit.INSTANCE;
            int value = intValue(field);
            if (!Objects.equals(value, getter.invoke())) setter.invoke(value);
            return Unit.INSTANCE;
        });
    }

    static int intValue(JTextComponent field) {
        int value;
        try {
            value = Integer.parseInt(field.getText());
        } catch (NumberFormatException failure) {
            throw new DialogPanel.InvalidInput("Enter a whole number");
        }
        if (field.getClientProperty(INTEGER_RANGE) instanceof IntRange range && !range.contains(value)) {
            throw new DialogPanel.InvalidInput("Enter a number between " + range.getFirst() + " and " + range.getLast());
        }
        return value;
    }

    static ValidationInfo integerValidation(ValidationInfoBuilder builder, JTextField field) {
        try {
            intValue(field);
            return null;
        } catch (DialogPanel.InvalidInput failure) {
            return builder.error(failure.getMessage());
        }
    }

    static void configureIntegerField(JTextField field, IntRange range, Integer keyboardStep) {
        field.putClientProperty(INTEGER_RANGE, range);
        field.setInputVerifier(new InputVerifier() {
            @Override public boolean verify(JComponent input) {
                try {
                    intValue(field);
                    return true;
                } catch (DialogPanel.InvalidInput failure) {
                    return false;
                }
            }
        });
        if (keyboardStep != null) {
            installStep(field, range, KeyEvent.VK_UP, keyboardStep.longValue());
            installStep(field, range, KeyEvent.VK_DOWN, -keyboardStep.longValue());
        }
    }

    private static void installStep(JTextField field, IntRange range, int key, long delta) {
        var action = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (!field.isEnabled() || !field.isEditable()) return;
                try {
                    long next = (long) Integer.parseInt(field.getText()) + delta;
                    int first = range == null ? Integer.MIN_VALUE : range.getFirst();
                    int last = range == null ? Integer.MAX_VALUE : range.getLast();
                    if (first <= last) field.setText(Long.toString(Math.max(first, Math.min(last, next))));
                } catch (NumberFormatException failure) {
                    // An incomplete value remains editable.
                }
            }
        };
        field.getInputMap().put(KeyStroke.getKeyStroke(key, 0), action);
        field.getActionMap().put(action, action);
    }
}

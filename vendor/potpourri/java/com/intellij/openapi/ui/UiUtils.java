package com.intellij.openapi.ui;

import java.awt.event.ActionEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public final class UiUtils {
    private UiUtils() {}

    public static void addKeyboardAction(JComponent component, KeyStroke[] strokes,
                                         Function1<? super ActionEvent, Unit> action) {
        addKeyboardAction(component, Arrays.asList(strokes), action);
    }

    public static void addKeyboardAction(JComponent component, List<? extends KeyStroke> strokes,
                                         Function1<? super ActionEvent, Unit> action) {
        Objects.requireNonNull(component);
        Objects.requireNonNull(strokes);
        Objects.requireNonNull(action);
        for (KeyStroke stroke : strokes) {
            component.registerKeyboardAction(action::invoke, stroke, JComponent.WHEN_FOCUSED);
        }
    }
}

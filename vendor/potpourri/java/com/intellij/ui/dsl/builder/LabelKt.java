package com.intellij.ui.dsl.builder;

import com.intellij.openapi.observable.properties.ObservableProperty;
import com.intellij.util.ui.UIUtil;
import java.lang.ref.WeakReference;
import javax.swing.JLabel;
import kotlin.Unit;

public final class LabelKt {
    private LabelKt() {}

    public static <T extends JLabel> Cell<T> bindText(Cell<T> cell, ObservableProperty<String> text) {
        var label = cell.getComponent();
        label.setText(text.get());
        var reference = new WeakReference<>(label);
        text.afterChange(ignored -> {
            UIUtil.invokeLaterIfNeeded(() -> {
                var current = reference.get();
                if (current != null) current.setText(text.get());
            });
            return Unit.INSTANCE;
        });
        return cell;
    }
}

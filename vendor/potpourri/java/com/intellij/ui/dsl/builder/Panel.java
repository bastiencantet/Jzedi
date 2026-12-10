package com.intellij.ui.dsl.builder;

import com.intellij.ui.dsl.gridLayout.UnscaledGaps;
import javax.swing.JLabel;
import kotlin.jvm.functions.Function1;

public interface Panel {
    Row row(JLabel label, Function1<? super Row, ?> content);
    Panel resizableColumn();
    Panel customize(UnscaledGaps gaps);

    default Row row(String label, Function1<? super Row, ?> content) {
        return row(new JLabel(label), content);
    }

    static Row row$default(Panel panel, JLabel label, Function1<? super Row, ?> content,
                           int mask, Object marker) {
        return panel.row((mask & 1) == 0 ? label : null, content);
    }
}

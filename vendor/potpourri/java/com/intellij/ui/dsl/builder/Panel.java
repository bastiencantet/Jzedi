package com.intellij.ui.dsl.builder;

import com.intellij.ui.dsl.gridLayout.UnscaledGaps;
import javax.swing.JLabel;
import kotlin.jvm.functions.Function1;

public interface Panel {
    Row row(JLabel label, Function1<? super Row, ?> content);
    Row group(String title, boolean indent, Function1<? super Panel, ?> content);
    Panel resizableColumn();
    Panel customize(UnscaledGaps gaps);

    default Row row(String label, Function1<? super Row, ?> content) {
        return row(new JLabel(label), content);
    }

    static Row group$default(Panel panel, String title, boolean indent, Function1<? super Panel, ?> content,
                             int mask, Object marker) {
        return panel.group(title, (mask & 2) != 0 || indent, content);
    }

    static Row row$default(Panel panel, JLabel label, Function1<? super Row, ?> content,
                           int mask, Object marker) {
        return panel.row((mask & 1) == 0 ? label : null, content);
    }
}

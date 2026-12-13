package com.intellij.ui.dsl.listCellRenderer;

import java.awt.Color;
import java.awt.Font;
import javax.swing.Icon;
import javax.swing.JList;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public interface LcrRow<T> {
    JList<? extends T> getList();
    T getValue();
    int getIndex();
    boolean getSelected();
    boolean getCellHasFocus();
    Color getBackground();
    void setBackground(Color color);
    void setFont(Font font);
    String getToolTipText();
    void setToolTipText(String text);
    void icon(Icon icon, Function1<? super LcrIconInitParams, Unit> init);
    void text(String text, Function1<? super LcrTextInitParams, Unit> init);

    static void icon$default(LcrRow<?> row, Icon icon, Function1<? super LcrIconInitParams, Unit> init, int mask, Object marker) {
        row.icon(icon, (mask & 2) == 0 ? init : null);
    }

    static void text$default(LcrRow<?> row, String text, Function1<? super LcrTextInitParams, Unit> init, int mask, Object marker) {
        row.text(text, (mask & 2) == 0 ? init : null);
    }
}

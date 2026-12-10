package com.intellij.ui;

import java.awt.Component;
import javax.swing.JList;
import javax.swing.ListCellRenderer;

public abstract class ColoredListCellRenderer<T> extends SimpleColoredComponent implements ListCellRenderer<T> {
    @Override
    public Component getListCellRendererComponent(JList<? extends T> list, T value, int index,
                                                  boolean selected, boolean hasFocus) {
        clear();
        setEnabled(list.isEnabled());
        setFont(list.getFont());
        setOpaque(true);
        setForeground(selected ? list.getSelectionForeground() : list.getForeground());
        setBackground(selected ? list.getSelectionBackground() : list.getBackground());
        customizeCellRenderer(list, value, index, selected, hasFocus);
        return this;
    }

    protected abstract void customizeCellRenderer(JList<? extends T> list, T value, int index,
                                                    boolean selected, boolean hasFocus);
}

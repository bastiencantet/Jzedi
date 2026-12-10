package com.intellij.ui;

import java.awt.Component;
import javax.swing.JTable;
import javax.swing.table.TableCellRenderer;

public abstract class ColoredTableCellRenderer extends SimpleColoredComponent implements TableCellRenderer {
    @Override public final Component getTableCellRendererComponent(JTable table, Object value,
            boolean selected, boolean focus, int row, int column) {
        clear();
        setOpaque(true);
        setFont(table.getFont());
        setForeground(selected ? table.getSelectionForeground() : table.getForeground());
        setBackground(selected ? table.getSelectionBackground() : table.getBackground());
        customizeCellRenderer(table, value, selected, focus, row, column);
        return this;
    }

    protected abstract void customizeCellRenderer(JTable table, Object value,
            boolean selected, boolean focus, int row, int column);
}

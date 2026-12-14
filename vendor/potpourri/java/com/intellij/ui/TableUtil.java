package com.intellij.ui;

import com.intellij.util.ui.ItemRemovable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.swing.JTable;

public final class TableUtil {
    private TableUtil() {}

    public static List<Object[]> removeSelectedItems(JTable table) {
        Objects.requireNonNull(table, "table");
        var model = table.getModel();
        if (!(model instanceof ItemRemovable removable)) {
            throw new IllegalArgumentException("Table model must implement ItemRemovable");
        }
        List<Object[]> removed = new ArrayList<>();
        if (table.getSelectionModel().isSelectionEmpty()) return removed;
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        if (table.getModel() != model) return removed;

        int[] selected = table.getSelectedRows();
        int[] rows = new int[selected.length];
        int columns = model.getColumnCount();
        for (int i = 0; i < selected.length; i++) {
            int row = table.convertRowIndexToModel(selected[i]);
            rows[i] = row;
            Object[] values = new Object[columns];
            for (int j = 0; j < columns; j++) values[j] = model.getValueAt(row, j);
            removed.add(values);
        }
        // Capture the complete view selection before sorter or model events can remap indexes.
        Arrays.sort(rows);
        for (int i = rows.length - 1; i >= 0; i--) removable.removeRow(rows[i]);

        int remaining = table.getRowCount();
        if (remaining == 0) table.clearSelection();
        else if (selected.length != 0 && table.getSelectionModel().isSelectionEmpty()) {
            int row = Math.min(selected[0], remaining - 1);
            table.setRowSelectionInterval(row, row);
        }
        return removed;
    }
}

package com.intellij.ui.table;

import com.intellij.util.ui.ListTableModel;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

public class TableView<Item> extends JBTable {
    private int visibleRows;

    public TableView() { this(new ListTableModel<>()); }
    public TableView(ListTableModel<Item> model) {
        super(model);
        applyDefaultSorting(model);
    }

    public void setMinRowHeight(int height) {
        setRowHeight(Math.max(height, getRowHeight()));
    }

    @SuppressWarnings("unchecked")
    public ListTableModel<Item> getListTableModel() { return (ListTableModel<Item>) getModel(); }
    public void setModelAndUpdateColumns(ListTableModel<Item> model) {
        setModel(model);
        createDefaultColumnsFromModel();
        applyDefaultSorting(model);
    }
    public List<Item> getItems() { return getListTableModel().getItems(); }
    @Override public void tableChanged(TableModelEvent event) {
        super.tableChanged(event);
        if ((event == null || event.getFirstRow() == TableModelEvent.HEADER_ROW)
                && getModel() instanceof ListTableModel<?> model)
            applyDefaultSorting(model);
    }

    private void applyDefaultSorting(ListTableModel<?> model) {
        setAutoCreateRowSorter(model.isSortable());
        var key = model.getDefaultSortKey();
        if (getRowSorter() != null && key != null && key.getColumn() < model.getColumnCount())
            getRowSorter().setSortKeys(List.of(key));
    }

    public Item getSelectedObject() {
        int row = getSelectedRow();
        return row < 0 ? null : getListTableModel().getRowValue(convertRowIndexToModel(row));
    }

    public List<Item> getSelectedObjects() {
        var values = new ArrayList<Item>();
        for (int row : getSelectedRows()) values.add(getListTableModel().getRowValue(convertRowIndexToModel(row)));
        return values;
    }

    public void setSelection(Collection<? extends Item> items) {
        var selection = getSelectionModel();
        boolean adjusting = selection.getValueIsAdjusting();
        selection.setValueIsAdjusting(true);
        try {
            selection.clearSelection();
            for (var item : items) {
                int row = getListTableModel().indexOf(item);
                if (row < 0) continue;
                int visible = convertRowIndexToView(row);
                if (visible >= 0) selection.addSelectionInterval(visible, visible);
            }
        } finally {
            selection.setValueIsAdjusting(adjusting);
        }
    }

    public void stopEditing() {
        if (isEditing()) getCellEditor().stopCellEditing();
    }
    public void setVisibleRowCount(int value) {
        if (value < 0) throw new IllegalArgumentException("Negative row count");
        visibleRows = value;
        revalidate();
    }
    @Override public Dimension getPreferredScrollableViewportSize() {
        var size = super.getPreferredScrollableViewportSize();
        if (visibleRows > 0) size.height = visibleRows * getRowHeight();
        return size;
    }
    @Override public TableCellRenderer getCellRenderer(int row, int column) {
        var model = getListTableModel();
        var renderer = model.getColumnInfo(convertColumnIndexToModel(column)).getRenderer(model.getRowValue(convertRowIndexToModel(row)));
        return renderer == null ? super.getCellRenderer(row, column) : renderer;
    }
    @Override public TableCellEditor getCellEditor(int row, int column) {
        var model = getListTableModel();
        var editor = model.getColumnInfo(convertColumnIndexToModel(column)).getEditor(model.getRowValue(convertRowIndexToModel(row)));
        return editor == null ? super.getCellEditor(row, column) : editor;
    }
}

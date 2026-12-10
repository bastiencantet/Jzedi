package com.intellij.ui.table;

import com.intellij.util.ui.ListTableModel;
import java.awt.Dimension;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

public class TableView<Item> extends JBTable {
    private int visibleRows;

    public TableView() { this(new ListTableModel<>()); }
    public TableView(ListTableModel<Item> model) { super(model); }

    @SuppressWarnings("unchecked")
    public ListTableModel<Item> getListTableModel() { return (ListTableModel<Item>) getModel(); }
    public void setModelAndUpdateColumns(ListTableModel<Item> model) { setModel(model); }
    @Override public void tableChanged(TableModelEvent event) {
        super.tableChanged(event);
        if ((event == null || event.getFirstRow() == TableModelEvent.HEADER_ROW)
                && getModel() instanceof ListTableModel<?> model)
            setAutoCreateRowSorter(model.isSortable());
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

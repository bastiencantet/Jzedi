package com.intellij.util.ui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import javax.swing.table.AbstractTableModel;

public class ListTableModel<Item> extends AbstractTableModel implements SortableColumnModel {
    private final ColumnInfo<? super Item, ?>[] columns;
    private final List<Item> items = new ArrayList<>();
    private boolean sortable = true;

    @SafeVarargs
    public ListTableModel(ColumnInfo<? super Item, ?>... columns) { this(columns, List.of()); }

    public ListTableModel(ColumnInfo<? super Item, ?>[] columns, List<? extends Item> items) {
        this.columns = columns.clone();
        this.items.addAll(items);
    }

    public List<Item> getItems() { return Collections.unmodifiableList(items); }
    public void setItems(List<? extends Item> values) {
        var copy = new ArrayList<>(values);
        items.clear();
        items.addAll(copy);
        fireTableDataChanged();
    }
    public Item getRowValue(int row) { return items.get(row); }
    public int indexOf(Item item) { return items.indexOf(item); }
    public void addRow(Item item) { insertRow(items.size(), item); }
    public void insertRow(int row, Item item) {
        items.add(row, item);
        fireTableRowsInserted(row, row);
    }
    public void addRows(Collection<? extends Item> values) {
        if (values.isEmpty()) return;
        int first = items.size();
        items.addAll(values);
        fireTableRowsInserted(first, items.size() - 1);
    }
    public void removeRow(int row) {
        items.remove(row);
        fireTableRowsDeleted(row, row);
    }

    public void setSortable(boolean value) {
        if (sortable == value) return;
        sortable = value;
        fireTableStructureChanged();
    }
    public boolean isSortable() { return sortable; }
    @Override public ColumnInfo<? super Item, ?>[] getColumnInfos() { return columns.clone(); }
    public ColumnInfo<? super Item, ?> getColumnInfo(int column) { return columns[column]; }
    @Override public int getRowCount() { return items.size(); }
    @Override public int getColumnCount() { return columns.length; }
    @Override public String getColumnName(int column) { return columns[column].getName(); }
    @Override public Class<?> getColumnClass(int column) { return columns[column].getColumnClass(); }
    @Override public boolean isCellEditable(int row, int column) { return columns[column].isCellEditable(items.get(row)); }
    @Override public Object getValueAt(int row, int column) { return columns[column].valueOf(items.get(row)); }
    @Override public void setValueAt(Object value, int row, int column) {
        if (!isCellEditable(row, column)) return;
        @SuppressWarnings("unchecked")
        var info = (ColumnInfo<? super Item, Object>) columns[column];
        info.setValue(items.get(row), value);
        fireTableCellUpdated(row, column);
    }
}

package com.intellij.util.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.table.AbstractTableModel;

public class ListTableModel<Item> extends AbstractTableModel implements SortableColumnModel, ItemRemovable {
    private ColumnInfo<? super Item, ?>[] columns;
    private final List<Item> items;
    private final RowSorter.SortKey sortKey;
    private boolean sortable = true;

    @SafeVarargs
    public ListTableModel(ColumnInfo<? super Item, ?>... columns) { this(columns, List.of()); }

    public ListTableModel(ColumnInfo<? super Item, ?>[] columns, List<? extends Item> items) {
        this(columns, new ArrayList<>(items), -1, SortOrder.UNSORTED);
    }

    public ListTableModel(ColumnInfo<? super Item, ?>[] columns, List<Item> items, int sortColumn) {
        this(columns, items, sortColumn, SortOrder.ASCENDING);
    }

    public ListTableModel(ColumnInfo<? super Item, ?>[] columns, List<Item> items, int sortColumn, SortOrder order) {
        this.columns = columns.clone();
        this.items = items;
        sortKey = sortColumn < 0 || order == SortOrder.UNSORTED ? null : new RowSorter.SortKey(sortColumn, order);
    }

    public RowSorter.SortKey getDefaultSortKey() { return sortKey; }

    public boolean setColumnInfos(ColumnInfo<? super Item, ?>[] infos) {
        if (Arrays.equals(columns, infos)) return false;
        columns = infos.clone();
        fireTableStructureChanged();
        return true;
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
    @Override public void removeRow(int row) {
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

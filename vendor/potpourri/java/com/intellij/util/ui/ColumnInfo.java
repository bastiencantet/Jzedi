package com.intellij.util.ui;

import java.util.Comparator;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

public abstract class ColumnInfo<Item, Aspect> {
    public static final ColumnInfo<?, ?>[] EMPTY_ARRAY = new ColumnInfo<?, ?>[0];
    private final String name;

    public ColumnInfo(String name) { this.name = name; }
    public String getName() { return name; }
    public abstract Aspect valueOf(Item item);
    public Class<?> getColumnClass() { return Object.class; }
    public boolean isCellEditable(Item item) { return false; }
    public void setValue(Item item, Aspect value) {}
    public TableCellRenderer getRenderer(Item item) { return null; }
    public TableCellEditor getEditor(Item item) { return null; }
    public Comparator<Item> getComparator() { return null; }
}

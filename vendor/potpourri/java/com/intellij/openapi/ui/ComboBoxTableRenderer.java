package com.intellij.openapi.ui;

import java.awt.Component;
import java.awt.event.MouseEvent;
import java.util.EventObject;
import javax.swing.*;
import javax.swing.event.CellEditorListener;
import javax.swing.event.ChangeEvent;
import javax.swing.event.EventListenerList;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

public class ComboBoxTableRenderer<T> extends JLabel implements TableCellRenderer, TableCellEditor {
    private final T[] values;
    private final EventListenerList listeners = new EventListenerList();
    private JComboBox<T> editor;
    private T value;
    private int clickCount = 1;

    public ComboBoxTableRenderer(T[] values) {
        this.values = values.clone();
        setOpaque(true);
    }

    public ComboBoxTableRenderer<T> withClickCount(int count) {
        clickCount = count;
        return this;
    }

    protected String getTextFor(T item) { return item == null ? "" : item.toString(); }
    protected Icon getIconFor(T item) { return null; }

    @Override public Component getTableCellRendererComponent(JTable table, Object selected, boolean highlight,
                                                              boolean focus, int row, int column) {
        @SuppressWarnings("unchecked") T item = (T) selected;
        setText(getTextFor(item));
        setIcon(getIconFor(item));
        setForeground(highlight ? table.getSelectionForeground() : table.getForeground());
        setBackground(highlight ? table.getSelectionBackground() : table.getBackground());
        return this;
    }

    @Override public Component getTableCellEditorComponent(JTable table, Object selected, boolean highlight,
                                                            int row, int column) {
        editor = new JComboBox<>(values);
        editor.setSelectedItem(selected);
        editor.addActionListener(event -> stopCellEditing());
        return editor;
    }

    public boolean isCellEditable(EventObject event) {
        return !(event instanceof MouseEvent click) || click.getClickCount() >= clickCount;
    }
    public boolean shouldSelectCell(EventObject event) { return true; }
    public Object getCellEditorValue() { return value; }

    public boolean stopCellEditing() {
        if (editor == null) return true;
        @SuppressWarnings("unchecked") T selected = (T) editor.getSelectedItem();
        value = selected;
        editor = null;
        var event = new ChangeEvent(this);
        for (var listener : listeners.getListeners(CellEditorListener.class)) listener.editingStopped(event);
        return true;
    }

    public void cancelCellEditing() {
        editor = null;
        var event = new ChangeEvent(this);
        for (var listener : listeners.getListeners(CellEditorListener.class)) listener.editingCanceled(event);
    }

    public void addCellEditorListener(CellEditorListener listener) { listeners.add(CellEditorListener.class, listener); }
    public void removeCellEditorListener(CellEditorListener listener) { listeners.remove(CellEditorListener.class, listener); }
}

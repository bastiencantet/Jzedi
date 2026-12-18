package com.intellij.ui;

import com.intellij.util.containers.Convertor;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.Locale;
import java.util.Objects;
import javax.swing.JTable;
import javax.swing.RowFilter;
import javax.swing.Timer;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;

public final class TableSpeedSearch {
    private static final String PROPERTY = "bridge.tableSpeedSearch";
    private final JTable table;
    private final StringBuilder pattern = new StringBuilder();
    private final Timer clear;
    private boolean filtering;
    private final Convertor<? super Object, String> text;

    public TableSpeedSearch(JTable table) { this(table, null); }

    public TableSpeedSearch(JTable table, Convertor<? super Object, String> text) {
        this.table = table;
        this.text = text;
        clear = new Timer(1200, event -> clearQuery());
        clear.setRepeats(false);

        table.addKeyListener(new KeyAdapter() {
            @Override public void keyTyped(KeyEvent event) {
                char character = event.getKeyChar();
                if (table.isEditing() || event.isControlDown() || event.isMetaDown() || Character.isISOControl(character))
                    return;
                pattern.append(character);
                update();
                clear.restart();
                event.consume();
            }

            @Override public void keyPressed(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.VK_ESCAPE && !pattern.isEmpty()) {
                    clearQuery();
                    event.consume();
                }
            }
        });
    }

    public static TableSpeedSearch installOn(JTable table) {
        return installOn(table, null);
    }

    public static TableSpeedSearch installOn(JTable table, Convertor<? super Object, String> text) {
        if (table.getClientProperty(PROPERTY) instanceof TableSpeedSearch existing) return existing;
        var search = new TableSpeedSearch(table, text);
        table.putClientProperty(PROPERTY, search);
        return search;
    }

    public void setFilteringMode(boolean enabled) {
        clearQuery();
        filtering = enabled;
    }

    private void clearQuery() {
        clear.stop();
        pattern.setLength(0);
        update();
    }

    private boolean matches(Object value, String query, String nullLabel) {
        String label = text == null ? Objects.toString(value, nullLabel) : text.convert(value);
        return label != null && label.toLowerCase(Locale.ROOT).contains(query);
    }

    private void update() {
        String query = pattern.toString().toLowerCase(Locale.ROOT);
        if (filtering && (table.getRowSorter() == null || table.getClientProperty("bridge.searchSorter") == table.getRowSorter())) {
            if (query.isEmpty() && table.getRowSorter() == null) return;
            @SuppressWarnings("unchecked") var sorter = (TableRowSorter<TableModel>) table.getRowSorter();
            if (sorter == null) {
                sorter = new TableRowSorter<>(table.getModel());
                table.setRowSorter(sorter);
                table.putClientProperty("bridge.searchSorter", sorter);
            }
            sorter.setRowFilter(query.isEmpty() ? null : new RowFilter<>() {
                @Override public boolean include(Entry<? extends TableModel, ? extends Integer> row) {
                    for (int i = 0; i < row.getValueCount(); i++)
                        if (matches(row.getValue(i), query, "")) return true;
                    return false;
                }
            });
        } else if (!query.isEmpty()) {
            for (int row = 0; row < table.getRowCount(); row++) {
                for (int column = 0; column < table.getColumnCount(); column++) {
                    if (!matches(table.getValueAt(row, column), query, "null")) continue;
                    table.setRowSelectionInterval(row, row);
                    table.scrollRectToVisible(table.getCellRect(row, column, true));
                    return;
                }
            }
        }
    }
}

package com.intellij.ui.table;

import com.intellij.util.ui.StatusText;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;

public class JBTable extends JTable {
    private boolean striped;
    private boolean antialias;
    private final StatusText empty = new StatusText(this);

    public JBTable() {}
    public JBTable(TableModel model) { super(model); }
    public StatusText getEmptyText() { return empty; }

    public void setStriped(boolean value) {
        striped = value;
        repaint();
    }

    @Override public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
        var component = super.prepareRenderer(renderer, row, column);
        if (striped && (row & 1) != 0 && !isCellSelected(row, column)
                && getBackground().equals(component.getBackground())) {
            var alternate = UIManager.getColor("Table.alternateRowColor");
            if (alternate != null) component.setBackground(alternate);
        }
        return component;
    }

    public void setEnableAntialiasing(boolean value) {
        antialias = value;
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics) {
        if (!antialias || !(graphics instanceof Graphics2D)) {
            super.paintComponent(graphics);
            return;
        }
        var copy = (Graphics2D) graphics.create();
        try {
            copy.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            super.paintComponent(copy);
        } finally {
            copy.dispose();
        }
    }

    @Override protected JTableHeader createDefaultTableHeader() { return new JBTableHeader(this); }

    public static class JBTableHeader extends JTableHeader {
        public JBTableHeader(JBTable table) { super(table.getColumnModel()); }
    }
}

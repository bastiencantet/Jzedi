package com.intellij.ui.table;

import com.intellij.util.ui.StatusText;
import javax.swing.JTable;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableModel;

public class JBTable extends JTable {
    private final StatusText empty = new StatusText(this);

    public JBTable() {}
    public JBTable(TableModel model) { super(model); }
    public StatusText getEmptyText() { return empty; }

    @Override protected JTableHeader createDefaultTableHeader() { return new JBTableHeader(this); }

    public static class JBTableHeader extends JTableHeader {
        public JBTableHeader(JBTable table) { super(table.getColumnModel()); }
    }
}

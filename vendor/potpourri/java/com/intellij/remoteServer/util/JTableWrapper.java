package com.intellij.remoteServer.util;

import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.ListTableModel;
import java.util.List;

public final class JTableWrapper<T> {
    private final ListTableModel<T> model;

    public JTableWrapper(JBTable table, Column<T>[] columns) {
        model = new ListTableModel<>(columns);
        table.setModel(model);
    }

    public void setInputRows(List<? extends T> rows) { model.setItems(rows); }
}

package com.intellij.remoteServer.util;

import com.intellij.util.ui.ColumnInfo;

public abstract class Column<T> extends ColumnInfo<T, Object> {
    protected Column(String name) { super(name); }
    public abstract Object getColumnValue(T row);
    @Override public final Object valueOf(T row) { return getColumnValue(row); }
}

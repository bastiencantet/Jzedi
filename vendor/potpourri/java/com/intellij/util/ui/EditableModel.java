package com.intellij.util.ui;

public interface EditableModel extends ItemRemovable {
    void addRow();
    void exchangeRows(int first, int second);
    boolean canExchangeRows(int first, int second);
}

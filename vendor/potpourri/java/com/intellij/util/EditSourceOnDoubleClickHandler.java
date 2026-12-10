package com.intellij.util;

import com.intellij.ui.DoubleClickListener;
import java.awt.event.MouseEvent;
import javax.swing.JTable;

public final class EditSourceOnDoubleClickHandler {
    private EditSourceOnDoubleClickHandler() {}

    public static void install(JTable table) {
        new DoubleClickListener() {
            @Override protected boolean onDoubleClick(MouseEvent event) {
                int row = table.rowAtPoint(event.getPoint());
                if (row < 0 || !table.isEnabled() || table.isEditing()) return false;
                if (!table.isRowSelected(row)) table.setRowSelectionInterval(row, row);
                return EditSourceOnEnterKeyHandler.open(table);
            }
        }.installOn(table);
    }
}

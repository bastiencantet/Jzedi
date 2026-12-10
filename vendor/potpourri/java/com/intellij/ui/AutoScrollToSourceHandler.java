package com.intellij.ui;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.util.EditSourceOnEnterKeyHandler;
import javax.swing.JTable;

public abstract class AutoScrollToSourceHandler {
    protected abstract boolean isAutoScrollMode();
    protected abstract void setAutoScrollMode(boolean enabled);

    public void install(JTable table) {
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && table.getSelectedRow() >= 0 && isAutoScrollMode())
                EditSourceOnEnterKeyHandler.open(table, false);
        });
    }

    public ToggleAction createToggleAction() {
        return new ToggleAction("Autoscroll to Source") {
            @Override public boolean isSelected(AnActionEvent event) { return isAutoScrollMode(); }
            @Override public void setSelected(AnActionEvent event, boolean selected) { setAutoScrollMode(selected); }
        };
    }
}

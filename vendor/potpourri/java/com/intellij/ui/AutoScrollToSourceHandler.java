package com.intellij.ui;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.ToggleAction;
import javax.swing.JTable;

public abstract class AutoScrollToSourceHandler {
    protected abstract boolean isAutoScrollMode();
    protected abstract void setAutoScrollMode(boolean enabled);

    public void install(JTable table) {
        table.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || table.getSelectedRow() < 0 || !isAutoScrollMode()) return;
            var context = DataManager.getInstance().getDataContext(table);
            var target = context.getData(CommonDataKeys.NAVIGATABLE);
            if (target != null && target.canNavigateToSource()) target.navigate(false);
        });
    }

    public ToggleAction createToggleAction() {
        return new ToggleAction("Autoscroll to Source") {
            @Override public boolean isSelected(AnActionEvent event) { return isAutoScrollMode(); }
            @Override public void setSelected(AnActionEvent event, boolean enabled) { setAutoScrollMode(enabled); }
        };
    }
}

package com.intellij.ui;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;

public class ToolbarDecorator {
    private final JComponent target;
    private final BooleanSupplier selected;
    private final List<AnAction> extra = new ArrayList<>();
    private AnActionButtonRunnable add, edit, remove;
    private AnActionButtonUpdater editUpdater, removeUpdater;
    private String addName, editName, removeName;

    private ToolbarDecorator(JComponent target, BooleanSupplier selected) {
        this.target = target;
        this.selected = selected;
    }

    public static ToolbarDecorator createDecorator(JTable table) {
        return new ToolbarDecorator(table, () -> table.getSelectedRow() >= 0);
    }

    public static ToolbarDecorator createDecorator(JList<?> list) {
        return new ToolbarDecorator(list, () -> !list.isSelectionEmpty())
                .setRemoveAction(button -> ListUtil.removeSelectedItems(list));
    }

    public ToolbarDecorator setAddActionName(String name) { addName = name; return this; }
    public ToolbarDecorator setEditActionName(String name) { editName = name; return this; }
    public ToolbarDecorator setRemoveActionName(String name) { removeName = name; return this; }

    public ToolbarDecorator setAddAction(AnActionButtonRunnable action) { add = action; return this; }
    public ToolbarDecorator setEditAction(AnActionButtonRunnable action) { edit = action; return this; }
    public ToolbarDecorator setRemoveAction(AnActionButtonRunnable action) { remove = action; return this; }
    public ToolbarDecorator setEditActionUpdater(AnActionButtonUpdater updater) { editUpdater = updater; return this; }
    public ToolbarDecorator setRemoveActionUpdater(AnActionButtonUpdater updater) { removeUpdater = updater; return this; }
    public ToolbarDecorator disableUpDownActions() { return this; }

    public ToolbarDecorator addExtraAction(AnAction action) {
        extra.add(action);
        return this;
    }

    private AnActionButton action(String label, AnActionButtonRunnable callback, boolean needsSelection,
                                  AnActionButtonUpdater updater) {
        var result = new AnActionButton(label) {
            @Override public void updateButton(AnActionEvent event) {
                event.getPresentation().setEnabled(canInvoke());
            }

            private boolean canInvoke() {
                return target.isEnabled() && (!needsSelection || selected.getAsBoolean());
            }

            @Override public void actionPerformed(AnActionEvent event) {
                if (!(target instanceof JList<?>) || canInvoke()) callback.run(this);
            }
        };
        result.setContextComponent(target);
        if (updater != null) result.addCustomUpdater(updater);
        return result;
    }

    public JPanel createPanel() {
        var actions = new DefaultActionGroup();
        if (add != null) actions.add(action(addName == null ? "Add" : addName, add, false, null));
        if (edit != null) actions.add(action(editName == null ? "Edit" : editName, edit, true, editUpdater));
        if (remove != null) actions.add(action(removeName == null ? "Remove" : removeName, remove, true, removeUpdater));
        for (AnAction extraAction : extra) actions.add(extraAction);
        var toolbar = ActionManager.getInstance().createActionToolbar(target instanceof JList<?> ? "List" : "Table", actions, true);
        toolbar.setTargetComponent(target);
        if (target instanceof JList<?> list) {
            toolbar.updateActionsImmediately();
            list.addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting()) toolbar.updateActionsImmediately();
            });
            list.addPropertyChangeListener("enabled", event -> toolbar.updateActionsImmediately());
        }

        var panel = new JPanel(new BorderLayout());
        panel.add(toolbar.getComponent(), BorderLayout.NORTH);
        panel.add(new JScrollPane(target), BorderLayout.CENTER);
        return panel;
    }
}

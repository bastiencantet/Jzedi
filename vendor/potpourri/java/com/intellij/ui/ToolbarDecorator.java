package com.intellij.ui;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.ui.table.TableView;
import com.intellij.util.ui.ElementProducer;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SortOrder;

public class ToolbarDecorator {
    private final JComponent target;
    private final BooleanSupplier selected;
    private final List<AnAction> extra = new ArrayList<>();
    private AnActionButtonRunnable add, edit, remove;
    private AnActionButtonUpdater editUpdater, removeUpdater, moveUpUpdater, moveDownUpdater;
    private BooleanSupplier canAdd = () -> true;
    private IntPredicate canMove;
    private boolean movesDisabled;
    private String addName, editName, removeName;

    private ToolbarDecorator(JComponent target, BooleanSupplier selected) {
        this.target = target;
        this.selected = selected;
    }

    public static ToolbarDecorator createDecorator(JTable table) {
        return new ToolbarDecorator(table, () -> table.getSelectedRow() >= 0);
    }

    public static <T> ToolbarDecorator createDecorator(TableView<T> table, ElementProducer<T> producer) {
        var decorator = createDecorator((JTable) table);
        decorator.canMove = direction -> movable(table, direction);
        decorator.setRemoveAction(button -> {
            var model = table.getModel();
            int[] selectedRows = table.getSelectedRows();
            if (selectedRows.length != 0 && finishEditing(table) && table.isEnabled() && table.getModel() == model
                    && Arrays.equals(selectedRows, table.getSelectedRows())) TableUtil.removeSelectedItems(table);
        });
        if (producer != null) {
            decorator.canAdd = producer::canCreateElement;
            decorator.setAddAction(button -> {
                var model = table.getListTableModel();
                if (!finishEditing(table) || table.getModel() != model || !table.isEnabled()
                        || !producer.canCreateElement()) return;
                T item = producer.createElement();
                if (item == null || table.getModel() != model || !table.isEnabled()) return;
                int index = model.getRowCount();
                model.addRow(item);
                if (table.getModel() == model) {
                    int view = table.convertRowIndexToView(index);
                    if (view >= 0) table.setRowSelectionInterval(view, view);
                }
            });
        }
        return decorator;
    }

    private static boolean finishEditing(JTable table) {
        return !table.isEditing() || table.getCellEditor().stopCellEditing();
    }

    private static boolean movable(TableView<?> table, int direction) {
        if (!table.isEnabled() || table.getSelectedRowCount() == 0
                || table.getRowCount() != table.getModel().getRowCount()) return false;
        var sorter = table.getRowSorter();
        if (sorter != null && sorter.getSortKeys().stream().anyMatch(key -> key.getSortOrder() != SortOrder.UNSORTED))
            return false;
        int[] rows = table.getSelectedRows();
        return rows[0] + direction >= 0 && rows[rows.length - 1] + direction < table.getRowCount();
    }

    private static <T> void moveRows(TableView<T> table, int direction) {
        var model = table.getListTableModel();
        int[] rows = table.getSelectedRows();
        if (!finishEditing(table) || table.getModel() != model || !movable(table, direction)
                || !Arrays.equals(rows, table.getSelectedRows())) return;
        var items = new ArrayList<>(model.getItems());
        for (int i = 0; i < rows.length; i++) {
            int row = rows[direction < 0 ? i : rows.length - 1 - i];
            Collections.swap(items, row, row + direction);
        }
        model.setItems(items);
        if (table.getModel() != model || !table.isEnabled() || model.getRowCount() != items.size()) return;
        var selection = table.getSelectionModel();
        boolean adjusting = selection.getValueIsAdjusting();
        selection.setValueIsAdjusting(true);
        try {
            selection.clearSelection();
            for (int row : rows) {
                int moved = table.convertRowIndexToView(row + direction);
                if (moved >= 0) selection.addSelectionInterval(moved, moved);
            }
        } finally {
            selection.setValueIsAdjusting(adjusting);
        }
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
    public ToolbarDecorator setMoveUpActionUpdater(AnActionButtonUpdater updater) { moveUpUpdater = updater; return this; }
    public ToolbarDecorator setMoveDownActionUpdater(AnActionButtonUpdater updater) { moveDownUpdater = updater; return this; }
    public ToolbarDecorator disableUpDownActions() { movesDisabled = true; return this; }

    public ToolbarDecorator addExtraAction(AnAction action) {
        extra.add(action);
        return this;
    }

    private AnActionButton action(String label, AnActionButtonRunnable callback, BooleanSupplier available,
                                  AnActionButtonUpdater updater) {
        var result = new AnActionButton(label) {
            @Override public void updateButton(AnActionEvent event) {
                event.getPresentation().setEnabled(canInvoke());
            }

            private boolean canInvoke() {
                return target.isEnabled() && available.getAsBoolean();
            }

            @Override public void actionPerformed(AnActionEvent event) {
                if ((canMove == null && !(target instanceof JList<?>)) || canInvoke()) callback.run(this);
            }
        };
        result.setContextComponent(target);
        if (updater != null) result.addCustomUpdater(updater);
        return result;
    }

    public JPanel createPanel() {
        var actions = new DefaultActionGroup();
        if (add != null) actions.add(action(addName == null ? "Add" : addName, add, canAdd, null));
        if (edit != null) actions.add(action(editName == null ? "Edit" : editName, edit, selected, editUpdater));
        if (remove != null) actions.add(action(removeName == null ? "Remove" : removeName, remove, selected, removeUpdater));
        if (canMove != null && !movesDisabled && target instanceof TableView<?> table) {
            actions.add(action("Move Up", button -> moveRows(table, -1), () -> canMove.test(-1), moveUpUpdater));
            actions.add(action("Move Down", button -> moveRows(table, 1), () -> canMove.test(1), moveDownUpdater));
        }
        for (AnAction extraAction : extra) actions.add(extraAction);
        var toolbar = ActionManager.getInstance().createActionToolbar(target instanceof JList<?> ? "List" : "Table", actions, true);
        toolbar.setTargetComponent(target);
        if (target instanceof JList<?> list) {
            toolbar.updateActionsImmediately();
            list.addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting()) toolbar.updateActionsImmediately();
            });
            list.addPropertyChangeListener("enabled", event -> toolbar.updateActionsImmediately());
        } else if (canMove != null && target instanceof JTable table) {
            toolbar.updateActionsImmediately();
            table.getSelectionModel().addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting()) toolbar.updateActionsImmediately();
            });
            table.addPropertyChangeListener("enabled", event -> toolbar.updateActionsImmediately());
        }

        var panel = new JPanel(new BorderLayout());
        panel.add(toolbar.getComponent(), BorderLayout.NORTH);
        panel.add(new JScrollPane(target), BorderLayout.CENTER);
        return panel;
    }
}

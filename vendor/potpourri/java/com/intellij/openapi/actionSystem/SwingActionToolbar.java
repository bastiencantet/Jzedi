package com.intellij.openapi.actionSystem;

import java.util.*;
import javax.swing.*;

public class SwingActionToolbar extends JToolBar implements ActionToolbar {
    private final String place;
    private final ActionGroup root;
    private JComponent target;
    private final Set<ActionGroup> expanded = Collections.newSetFromMap(new IdentityHashMap<>());
    private int visited;

    protected SwingActionToolbar(String place, ActionGroup root, boolean horizontal) {
        super(horizontal ? HORIZONTAL : VERTICAL);
        this.place = place;
        this.root = root;
        setFloatable(false);
    }

    public JComponent getComponent() { return this; }
    public ActionGroup getActionGroup() { return root; }
    public void setTargetComponent(JComponent target) { this.target = target; }
    public void setLayoutPolicy(int policy) { putClientProperty("layoutPolicy", policy); }

    private DataContext snapshot() {
        return com.intellij.ide.DataManager.getInstance().getDataContext(target == null ? this : target);
    }

    private AnActionEvent updateAction(AnAction action, DataContext context) {
        var event = AnActionEvent.forToolbar(action, place, context);
        action.update(event);
        return event;
    }

    public void updateActionsImmediately() {
        removeAll();
        visited = 0;
        append(root, snapshot(), true, 0);
        revalidate();
        repaint();
    }

    private void append(AnAction action, DataContext context, boolean enabled, int depth) {
        if (depth > 32 || ++visited > 512) throw new IllegalStateException("Toolbar expansion limit reached");
        if (action instanceof com.intellij.openapi.actionSystem.Separator) { addSeparator(); return; }
        AnActionEvent event;
        try {
            event = updateAction(action, context);
        } catch (LinkageError unavailable) {
            String name = action.getTemplatePresentation().getText();
            if (name == null || name.isBlank()) name = action.getClass().getName();
            var disabled = new JButton(name + " · Unavailable (" + unavailable + ")");
            disabled.setEnabled(false);
            add(disabled);
            return;
        }
        var presentation = event.getPresentation();
        if (!presentation.isVisible()) return;
        enabled &= presentation.isEnabled();
        boolean performGroup = depth > 0 && presentation.isPerformGroup();
        boolean popup = action instanceof ActionGroup && depth > 0 && presentation.isPopupGroup();
        if (!(action instanceof ActionGroup) || popup || performGroup) {
            String label = presentation.getText();
            if (label == null || label.isBlank()) label = presentation.getDescription();
            if (label == null || label.isBlank()) label = event.getActionManager().getId(action);
            if (label == null || label.isBlank()) label = action.getClass().getSimpleName();
            if (label.isBlank()) label = action.getClass().getName();
            var button = new JButton(label, presentation.getIcon());
            button.setEnabled(enabled);
            button.setToolTipText(presentation.getDescription());
            button.addActionListener(ignored -> {
                if (button.getParent() != this || !isEnabled()) return;
                var current = updateAction(action, snapshot());
                if (!current.getPresentation().isEnabledAndVisible()) return;
                if (action instanceof ActionGroup group && !current.getPresentation().isPerformGroup()) {
                    if (!expanded.remove(group)) expanded.add(group);
                } else {
                    action.actionPerformed(current);
                }
                updateActionsImmediately();
            });
            add(button);
        }
        if (action instanceof ActionGroup group && !performGroup && (!popup || expanded.contains(group))) {
            for (var child : group.getChildren(event)) append(child, context, enabled, depth + 1);
        }
    }
}

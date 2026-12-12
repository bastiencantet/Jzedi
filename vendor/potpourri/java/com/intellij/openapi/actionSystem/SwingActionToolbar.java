package com.intellij.openapi.actionSystem;

import com.intellij.openapi.actionSystem.ex.CustomComponentAction;
import java.util.*;
import javax.swing.*;

public class SwingActionToolbar extends JToolBar implements ActionToolbar {
    private final String place;
    private final ActionGroup root;
    private JComponent target;
    private final Set<ActionGroup> expanded = Collections.newSetFromMap(new IdentityHashMap<>());
    private Map<AnAction, JComponent> customComponents = new IdentityHashMap<>();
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
        if (com.intellij.openapi.application.ServiceActionExecution.isRunning(action, event))
            event.getPresentation().setEnabled(false);
        return event;
    }

    public void updateActionsImmediately() {
        removeAll();
        visited = 0;
        var previousComponents = customComponents;
        customComponents = new IdentityHashMap<>();
        append(root, snapshot(), true, 0, previousComponents);
        revalidate();
        repaint();
    }

    private void append(AnAction action, DataContext context, boolean enabled, int depth,
                        Map<AnAction, JComponent> previousComponents) {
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
        if (action instanceof CustomComponentAction custom) {
            var component = previousComponents.remove(action);
            if (component == null) component = custom.createCustomComponent(presentation, place);
            custom.updateCustomComponent(component, presentation);
            component.setEnabled(enabled);
            customComponents.put(action, component);
            add(component);
            return;
        }
        boolean performGroup = depth > 0 && presentation.isPerformGroup();
        boolean popup = action instanceof ActionGroup && depth > 0 && presentation.isPopupGroup();
        if (!(action instanceof ActionGroup) || popup || performGroup) {
            String label = presentation.getText();
            if (label == null || label.isBlank()) label = presentation.getDescription();
            if (label == null || label.isBlank()) label = event.getActionManager().getId(action);
            if (label == null || label.isBlank()) label = action.getClass().getSimpleName();
            if (label.isBlank()) label = action.getClass().getName();
            AbstractButton button;
            if (action instanceof Toggleable) {
                button = new JToggleButton(label, presentation.getIcon(), Toggleable.isSelected(presentation));
            } else {
                button = new JButton(label, presentation.getIcon());
            }
            button.setEnabled(enabled);
            button.setToolTipText(presentation.getDescription());
            button.addActionListener(ignored -> {
                if (button.getParent() != this || !isEnabled()) return;
                var current = updateAction(action, snapshot());
                if (!current.getPresentation().isEnabledAndVisible()) return;
                if (action instanceof ActionGroup group && !current.getPresentation().isPerformGroup()) {
                    if (!expanded.remove(group)) expanded.add(group);
                } else {
                    com.intellij.openapi.actionSystem.ex.ActionUtil.performAction(action, current);
                }
                updateActionsImmediately();
            });
            add(button);
        }
        if (action instanceof ActionGroup group && !performGroup && (!popup || expanded.contains(group))) {
            for (var child : group.getChildren(event)) append(child, context, enabled, depth + 1, previousComponents);
        }
    }
}

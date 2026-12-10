package com.intellij.openapi.actionSystem;

import java.awt.Component;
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
    public void setTargetComponent(JComponent target) { this.target = target; }
    public void setLayoutPolicy(int policy) { putClientProperty("layoutPolicy", policy); }

    private DataContext snapshot() {
        var providers = new ArrayList<DataProvider>();
        for (Component c = target == null ? this : target; c != null; c = c.getParent()) {
            if (c instanceof UiDataProvider provider) {
                var values = new HashMap<String, Object>();
                provider.uiDataSnapshot(new DataSink() {
                    public <T> void set(DataKey<T> key, T value) {
                        if (value != null) values.putIfAbsent(key.getName(), value);
                    }
                });
                providers.add(values::get);
            }
            if (c instanceof DataProvider provider) providers.add(provider);
        }
        return name -> {
            for (var provider : providers) {
                Object value = provider.getData(name);
                if (value != null) return value;
            }
            return null;
        };
    }

    private AnActionEvent updateAction(AnAction action, DataContext context) {
        var event = AnActionEvent.createFromAnAction(action, null, place, context);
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
        var event = updateAction(action, context);
        var presentation = event.getPresentation();
        if (!presentation.isVisible()) return;
        enabled &= presentation.isEnabled();
        boolean popup = action instanceof ActionGroup && depth > 0 && presentation.isPopupGroup();
        if (!(action instanceof ActionGroup) || popup) {
            var button = new JButton(presentation.getText(), presentation.getIcon());
            button.setEnabled(enabled);
            button.setToolTipText(presentation.getDescription());
            button.addActionListener(ignored -> {
                var current = updateAction(action, snapshot());
                if (!current.getPresentation().isEnabledAndVisible()) return;
                if (action instanceof ActionGroup group) {
                    if (!expanded.remove(group)) expanded.add(group);
                } else {
                    action.actionPerformed(current);
                }
                updateActionsImmediately();
            });
            add(button);
        }
        if (action instanceof ActionGroup group && (!popup || expanded.contains(group))) {
            for (var child : group.getChildren(event)) append(child, context, enabled, depth + 1);
        }
    }
}

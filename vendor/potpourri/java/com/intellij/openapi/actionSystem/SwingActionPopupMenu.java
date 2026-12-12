package com.intellij.openapi.actionSystem;

import java.awt.Component;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;

public final class SwingActionPopupMenu extends JPopupMenu implements ActionPopupMenu {
    private final SwingActionToolbar actions;
    private JComponent target;

    SwingActionPopupMenu(String place, ActionGroup group) {
        actions = new SwingActionToolbar(place, group, false, true);
        add(actions);
    }

    @Override public JPopupMenu getComponent() { return this; }
    @Override public void setTargetComponent(JComponent value) { target = value; }

    public JComponent prepare(JComponent invoker) {
        actions.setTargetComponent(target == null ? invoker : target);
        return actions;
    }

    @Override public void show(Component invoker, int x, int y) {
        prepare(invoker instanceof JComponent component ? component : null);
        actions.updateActionsImmediately();
        super.show(invoker, x, y);
    }
}

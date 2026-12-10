package com.intellij.util.ui.table;

import java.awt.Component;
import java.awt.Container;
import java.awt.FocusTraversalPolicy;
import java.util.List;

/** Re-evaluate the order on every traversal so dialog state changes take effect immediately. */
public abstract class ComponentsListFocusTraversalPolicy extends FocusTraversalPolicy {
    protected abstract List<Component> getOrderedComponents();

    private Component next(Container root, Component current, int direction) {
        List<Component> order = getOrderedComponents();
        int size = order.size();
        int index = current == null ? -1 : order.indexOf(current);
        if (index < 0 && direction < 0) index = 0;
        for (int step = 0; step < size; step++) {
            index = Math.floorMod(index + direction, size);
            Component candidate = order.get(index);
            if (candidate == null || !candidate.isFocusable()) continue;
            Component ancestor = candidate;
            while (ancestor != null && ancestor != root && ancestor.isVisible() && ancestor.isEnabled())
                ancestor = ancestor.getParent();
            if (ancestor == root && root.isVisible() && root.isEnabled()) return candidate;
        }
        return null;
    }

    @Override public Component getComponentAfter(Container root, Component current) { return next(root, current, 1); }
    @Override public Component getComponentBefore(Container root, Component current) { return next(root, current, -1); }
    @Override public Component getFirstComponent(Container root) { return next(root, null, 1); }
    @Override public Component getLastComponent(Container root) { return next(root, null, -1); }
    @Override public Component getDefaultComponent(Container root) { return getFirstComponent(root); }
}

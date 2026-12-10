package com.intellij.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.FocusTraversalPolicy;
import java.util.List;

public class ListFocusTraversalPolicy extends FocusTraversalPolicy {
    private final List<? extends Component> order;

    public ListFocusTraversalPolicy(List<? extends Component> order) {
        this.order = List.copyOf(order);
    }

    private Component next(int position, int step) {
        for (int count = 0; count < order.size(); count++) {
            position = Math.floorMod(position + step, order.size());
            Component candidate = order.get(position);
            if (candidate.isShowing() && candidate.isEnabled() && candidate.isFocusable()) return candidate;
        }
        return null;
    }

    @Override public Component getComponentAfter(Container root, Component current) {
        return next(order.indexOf(current), 1);
    }

    @Override public Component getComponentBefore(Container root, Component current) {
        return next(Math.max(0, order.indexOf(current)), -1);
    }

    @Override public Component getFirstComponent(Container root) { return next(-1, 1); }
    @Override public Component getLastComponent(Container root) { return next(0, -1); }
    @Override public Component getDefaultComponent(Container root) { return getFirstComponent(root); }
}

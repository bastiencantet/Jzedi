package com.intellij.ui;

import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.IdentityHashMap;
import java.util.Map;

public abstract class ClickListener {
    private final Map<Component, MouseAdapter> listeners = new IdentityHashMap<>();

    public void installOn(Component component) { installOn(component, false); }

    public void installOn(Component component, boolean allowDrag) {
        uninstall(component);
        var listener = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (!event.isConsumed() && onClick(event, event.getClickCount())) event.consume();
            }
        };
        listeners.put(component, listener);
        component.addMouseListener(listener);
    }

    public void uninstall(Component component) {
        var listener = listeners.remove(component);
        if (listener != null) component.removeMouseListener(listener);
    }

    public abstract boolean onClick(MouseEvent event, int clickCount);
}

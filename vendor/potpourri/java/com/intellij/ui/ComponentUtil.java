package com.intellij.ui;

import java.awt.Component;
import java.util.Objects;
import javax.swing.JComponent;

public final class ComponentUtil {
    private static final Object SHOWING = new Object();

    private ComponentUtil() {}

    public static boolean isShowing(Component component, boolean acceptHeadless) {
        Objects.requireNonNull(component);
        if (acceptHeadless && Boolean.getBoolean("java.awt.headless")) return true;
        if (component.isShowing()) return true;
        for (Component current = component; current != null; current = current.getParent()) {
            if (current instanceof JComponent view && Boolean.TRUE.equals(view.getClientProperty(SHOWING))) {
                return true;
            }
        }
        return false;
    }

    public static void markAsShowing(JComponent component, boolean showing) {
        Objects.requireNonNull(component);
        if (!Boolean.getBoolean("java.awt.headless")) forceMarkAsShowing(component, showing);
    }

    public static void forceMarkAsShowing(JComponent component, boolean showing) {
        component.putClientProperty(SHOWING, showing ? Boolean.TRUE : null);
    }
}

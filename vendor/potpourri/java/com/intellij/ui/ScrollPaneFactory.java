package com.intellij.ui;

import com.intellij.ui.components.JBScrollPane;
import java.awt.Component;
import javax.swing.BorderFactory;
import javax.swing.JScrollPane;

public final class ScrollPaneFactory {
    private ScrollPaneFactory() {}

    public static JScrollPane createScrollPane(Component component) {
        return new JBScrollPane(component);
    }

    public static JScrollPane createScrollPane(Component component, boolean withoutBorder) {
        var pane = createScrollPane(component);
        if (withoutBorder) pane.setBorder(BorderFactory.createEmptyBorder());
        return pane;
    }
}

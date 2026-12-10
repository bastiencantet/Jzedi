package com.intellij.ui.components;

import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import javax.swing.text.JTextComponent;

public final class TextComponentEmptyText {
    private TextComponentEmptyText() {}

    public static void setupPlaceholderVisibility(JTextComponent component) {
        component.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent event) { component.repaint(); }
            @Override public void focusLost(FocusEvent event) { component.repaint(); }
        });
    }
}

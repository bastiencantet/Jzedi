package com.intellij.openapi.editor.markup;

import com.intellij.openapi.actionSystem.AnAction;
import javax.swing.Icon;

public abstract class GutterIconRenderer {
    public enum Alignment { LEFT, CENTER, RIGHT, LINE_NUMBERS }

    public abstract Icon getIcon();
    public String getTooltipText() { return null; }
    public AnAction getClickAction() { return null; }
    public Alignment getAlignment() { return Alignment.CENTER; }
    public boolean isNavigateAction() { return false; }
    @Override public abstract boolean equals(Object other);
    @Override public abstract int hashCode();
}

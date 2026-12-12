package com.intellij.ui.dsl.listCellRenderer;

public abstract class LcrInitParams {
    public enum Align { LEFT, CENTER, RIGHT }
    private Align align = Align.LEFT;
    private String accessibleName;
    public final Align getAlign() { return align; }
    public final void setAlign(Align align) { this.align = java.util.Objects.requireNonNull(align); }
    public final String getAccessibleName() { return accessibleName; }
    public final void setAccessibleName(String name) { accessibleName = name; }
}

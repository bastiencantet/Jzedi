package com.intellij.execution.services;

public record ServiceViewItemState(boolean isSelected, boolean isExpanded, boolean isLeaf, boolean hasFocus) {
    public boolean getSelected() { return isSelected; }
    public boolean getExpanded() { return isExpanded; }
    public boolean getLeaf() { return isLeaf; }
    public boolean getHasFocus() { return hasFocus; }
}

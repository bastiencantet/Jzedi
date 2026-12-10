package com.intellij.ide;

public interface TreeExpander {
    void expandAll();
    boolean canExpand();
    default boolean isExpandAllVisible() { return true; }
    default boolean isExpandAllEnabled() { return canExpand(); }
    void collapseAll();
    boolean canCollapse();
    default boolean isCollapseAllVisible() { return true; }
}

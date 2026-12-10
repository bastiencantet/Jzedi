package com.intellij.ui;

import java.awt.Component;
import javax.swing.JTree;
import javax.swing.tree.TreeCellRenderer;

public abstract class ColoredTreeCellRenderer extends SimpleColoredComponent implements TreeCellRenderer {
    @Override public Component getTreeCellRendererComponent(
            JTree tree, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
        clear();
        setFont(tree.getFont());
        setForeground(selected ? javax.swing.UIManager.getColor("Tree.selectionForeground") : tree.getForeground());
        customizeCellRenderer(tree, value, selected, expanded, leaf, row, focus);
        return this;
    }

    public abstract void customizeCellRenderer(
            JTree tree, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus);
}

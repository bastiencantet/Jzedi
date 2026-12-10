package com.intellij.util.ui.tree;

import com.intellij.util.containers.JBTreeTraverser;
import javax.swing.JTree;
import javax.swing.tree.TreeNode;

public final class TreeUtil {
    private TreeUtil() {}

    public static <T extends TreeNode> JBTreeTraverser<T> treeNodeTraverser(T node) {
        return new JBTreeTraverser<>(node);
    }

    public static void expandAll(JTree tree) {
        for (int row = 0; row < tree.getRowCount() && row < 4096; row++) tree.expandRow(row);
    }
}

package com.intellij.util.ui.tree;

import com.intellij.util.containers.JBTreeTraverser;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.tree.TreeNode;

public final class TreeUtil {
    private TreeUtil() {}

    public static <T extends TreeNode> JBTreeTraverser<T> treeNodeTraverser(T node) {
        return new JBTreeTraverser<>(node);
    }

    public static void installActions(JTree tree) {
        var input = tree.getInputMap(JComponent.WHEN_FOCUSED);
        var enter = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0);
        if (input.get(enter) != null) return;
        String action = "toggle-selected-tree-node";
        input.put(enter, action);
        tree.getActionMap().put(action, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                var path = tree.getSelectionPath();
                if (path == null || tree.getModel().isLeaf(path.getLastPathComponent())) return;
                if (tree.isExpanded(path)) tree.collapsePath(path);
                else tree.expandPath(path);
            }
        });
    }

    public static void expand(JTree tree, int depth) {
        for (int row = 0; row < tree.getRowCount() && row < 4096; row++) {
            var path = tree.getPathForRow(row);
            if (path != null && path.getPathCount() <= depth) tree.expandPath(path);
        }
    }

    public static void expandAll(JTree tree) {
        expand(tree, Integer.MAX_VALUE);
    }
}

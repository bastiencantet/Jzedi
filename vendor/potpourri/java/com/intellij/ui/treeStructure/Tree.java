package com.intellij.ui.treeStructure;

import java.lang.reflect.Array;
import java.util.ArrayList;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;

public class Tree extends JTree {
    public Tree() {
        this(new DefaultMutableTreeNode());
    }

    public Tree(TreeNode root) {
        this(new DefaultTreeModel(root));
    }

    public Tree(TreeModel model) {
        super(model);
        setOpaque(false);
    }

    @SuppressWarnings("unchecked")
    public <T> T[] getSelectedNodes(Class<T> nodeType, NodeFilter<? super T> filter) {
        var nodes = new ArrayList<T>();
        TreePath[] selection = getSelectionPaths();
        if (selection != null) {
            for (TreePath path : selection) {
                Object last = path.getLastPathComponent();
                if (nodeType.isInstance(last)) {
                    T node = nodeType.cast(last);
                    if (filter == null || filter.accept(node)) nodes.add(node);
                }
            }
        }
        return nodes.toArray((T[]) Array.newInstance(nodeType, nodes.size()));
    }

    @FunctionalInterface
    public interface NodeFilter<T> {
        boolean accept(T node);
    }
}

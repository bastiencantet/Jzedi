package com.intellij.ui.treeStructure;

import com.intellij.util.ui.StatusText;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreePath;
import java.awt.Component;

public class SimpleTree extends Tree {
    private final StatusText emptyText = new StatusText(this);

    public SimpleTree() {
        setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree tree, Object value,
                    boolean selected, boolean expanded, boolean leaf, int row, boolean focused) {
                super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focused);
                var node = nodeFor(value);
                if (node != null && node.getPresentation().getIcon(false) != null)
                    setIcon(node.getPresentation().getIcon(false));
                return this;
            }
        });
    }

    public StatusText getEmptyText() { return emptyText; }
    public SimpleNode getSelectedNode() { return getNodeFor(getSelectionPath()); }
    public SimpleNode getNodeFor(TreePath path) { return path == null ? null : nodeFor(path.getLastPathComponent()); }

    private static SimpleNode nodeFor(Object value) {
        if (value instanceof DefaultMutableTreeNode wrapper) value = wrapper.getUserObject();
        return value instanceof SimpleNode node ? node : null;
    }
}

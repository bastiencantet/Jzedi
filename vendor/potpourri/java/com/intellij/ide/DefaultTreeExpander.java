package com.intellij.ide;

import com.intellij.util.ui.tree.TreeUtil;
import javax.swing.JTree;

public final class DefaultTreeExpander implements TreeExpander {
    private final JTree tree;
    public DefaultTreeExpander(JTree tree) { this.tree = tree; }

    @Override public void expandAll() { TreeUtil.expandAll(tree); }

    @Override public boolean canExpand() {
        for (int row = 0; row < tree.getRowCount(); row++) {
            var path = tree.getPathForRow(row);
            if (path != null && !tree.isExpanded(path) && !tree.getModel().isLeaf(path.getLastPathComponent()))
                return true;
        }
        return false;
    }

    @Override public void collapseAll() {
        for (int row = tree.getRowCount() - 1; row >= 0; row--) {
            var path = tree.getPathForRow(row);
            if (path != null && path.getPathCount() > 1) tree.collapsePath(path);
            else if (tree.isRootVisible()) tree.collapseRow(row);
        }
    }

    @Override public boolean canCollapse() {
        for (int row = 0; row < tree.getRowCount(); row++) {
            var path = tree.getPathForRow(row);
            if (path != null && (path.getPathCount() > 1 || tree.isRootVisible()) && tree.isExpanded(path))
                return true;
        }
        return false;
    }
}

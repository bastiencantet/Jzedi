package com.intellij.ide;

import com.intellij.util.ui.tree.TreeUtil;
import javax.swing.JTree;

public class DefaultTreeExpander implements TreeExpander {
    private final kotlin.jvm.functions.Function0<? extends JTree> current;
    public DefaultTreeExpander(JTree tree) { this(() -> tree); }
    public DefaultTreeExpander(kotlin.jvm.functions.Function0<? extends JTree> current) {
        this.current = java.util.Objects.requireNonNull(current);
    }

    @Override public void expandAll() {
        var tree = current.invoke();
        if (tree != null) TreeUtil.expandAll(tree);
    }

    @Override public boolean canExpand() {
        var tree = current.invoke();
        if (tree == null) return false;
        for (int row = 0; row < tree.getRowCount(); row++) {
            var path = tree.getPathForRow(row);
            if (path != null && !tree.isExpanded(path) && !tree.getModel().isLeaf(path.getLastPathComponent()))
                return true;
        }
        return false;
    }

    @Override public void collapseAll() {
        var tree = current.invoke();
        if (tree == null) return;
        for (int row = tree.getRowCount() - 1; row >= 0; row--) {
            var path = tree.getPathForRow(row);
            if (path != null && path.getPathCount() > 1) tree.collapsePath(path);
            else if (tree.isRootVisible()) tree.collapseRow(row);
        }
    }

    @Override public boolean canCollapse() {
        var tree = current.invoke();
        if (tree == null) return false;
        for (int row = 0; row < tree.getRowCount(); row++) {
            var path = tree.getPathForRow(row);
            if (path != null && (path.getPathCount() > 1 || tree.isRootVisible()) && tree.isExpanded(path))
                return true;
        }
        return false;
    }
}

package com.intellij.ui.treeStructure;

import com.intellij.openapi.application.ApplicationManager;
import javax.swing.JTree;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultMutableTreeNode;

public final class AutoExpandSimpleNodeListener implements TreeModelListener {
    private final JTree tree;
    public AutoExpandSimpleNodeListener(JTree tree) { this.tree = tree; }

    @Override public void treeNodesChanged(TreeModelEvent event) {}
    @Override public void treeNodesRemoved(TreeModelEvent event) {}
    @Override public void treeNodesInserted(TreeModelEvent event) { expandLater(); }
    @Override public void treeStructureChanged(TreeModelEvent event) { expandLater(); }

    private void expandLater() {
        var model = tree.getModel();
        ApplicationManager.getApplication().invokeLater(() -> {
            if (tree.getModel() != model) return;
            for (int row = 0; row < tree.getRowCount() && row < 4096; row++) {
                var path = tree.getPathForRow(row);
                if (path == null) continue;
                Object value = path.getLastPathComponent();
                if (value instanceof DefaultMutableTreeNode wrapper) value = wrapper.getUserObject();
                if (value instanceof SimpleNode node && node.isAutoExpandNode()) tree.expandPath(path);
            }
            potpourri.WindowPool.uiChangeNotifier().run();
        });
    }
}

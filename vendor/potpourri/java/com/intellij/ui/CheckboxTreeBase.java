package com.intellij.ui;

import com.intellij.ui.treeStructure.Tree;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultTreeModel;
import kotlin.jvm.internal.DefaultConstructorMarker;

public class CheckboxTreeBase extends Tree {
    public record CheckPolicy(boolean checkChildren, boolean uncheckChildren, boolean checkParent,
                              boolean uncheckParent, boolean singleSelection) {
        public CheckPolicy(boolean checkChildren, boolean uncheckChildren, boolean checkParent, boolean uncheckParent) {
            this(checkChildren, uncheckChildren, checkParent, uncheckParent, false);
        }

        public CheckPolicy(boolean checkChildren, boolean uncheckChildren, boolean checkParent, boolean uncheckParent,
                           boolean singleSelection, int mask, DefaultConstructorMarker marker) {
            this((mask & 1) != 0 || checkChildren, (mask & 2) != 0 || uncheckChildren,
                 (mask & 4) == 0 && checkParent, (mask & 8) == 0 && uncheckParent,
                 (mask & 16) == 0 && singleSelection);
        }
    }

    private final CheckPolicy policy;
    private final List<CheckboxTreeListener> listeners = new ArrayList<>();

    protected CheckboxTreeBase(CheckboxTree.CheckboxTreeCellRenderer renderer, CheckedTreeNode root, CheckPolicy policy) {
        super(root);
        this.policy = policy;
        setCellRenderer(renderer);
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.getClickCount() != 1) return;
                var path = getPathForLocation(event.getX(), event.getY());
                if (path == null || !(path.getLastPathComponent() instanceof CheckedTreeNode node)) return;
                var bounds = getPathBounds(path);
                if (bounds != null && event.getX() - bounds.x < 20) setNodeState(node, !node.isChecked());
            }
        });
    }

    public void addCheckboxTreeListener(CheckboxTreeListener listener) { listeners.add(listener); }

    public void setNodeState(CheckedTreeNode node, boolean checked) {
        if (!isEnabled() || !node.isEnabled()) return;
        setChecked(node, checked, checked ? policy.checkChildren() : policy.uncheckChildren());
        if (checked && policy.singleSelection()) {
            var root = (CheckedTreeNode) getModel().getRoot();
            var enumeration = root.depthFirstEnumeration();
            while (enumeration.hasMoreElements()) {
                if (enumeration.nextElement() instanceof CheckedTreeNode other && other != node && other.isLeaf())
                    setChecked(other, false, false);
            }
        }
        var parent = node.getParent();
        while (parent instanceof CheckedTreeNode ancestor && ancestor.isEnabled()) {
            boolean anyChecked = false;
            for (int index = 0; index < ancestor.getChildCount(); index++) {
                if (ancestor.getChildAt(index) instanceof CheckedTreeNode child && child.isChecked()) {
                    anyChecked = true;
                    break;
                }
            }
            if (anyChecked ? policy.checkParent() : policy.uncheckParent()) setChecked(ancestor, anyChecked, false);
            parent = ancestor.getParent();
        }
    }

    private void setChecked(CheckedTreeNode node, boolean checked, boolean descendants) {
        if (!node.isEnabled()) return;
        if (node.isChecked() != checked) {
            var observers = List.copyOf(listeners);
            for (var listener : observers) listener.nodeStateWillChange(node);
            node.setChecked(checked);
            if (getModel() instanceof DefaultTreeModel model) model.nodeChanged(node);
            for (var listener : observers) listener.nodeStateChanged(node);
        }
        if (!descendants) return;
        for (int index = 0; index < node.getChildCount(); index++) {
            if (node.getChildAt(index) instanceof CheckedTreeNode child) setChecked(child, checked, true);
        }
    }
}

package com.intellij.util.ui.tree;

import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;

public abstract class TreeModelAdapter implements TreeModelListener {
    public enum EventType { StructureChanged, NodesChanged, NodesInserted, NodesRemoved }

    protected void process(TreeModelEvent event, EventType type) {}

    @Override public void treeStructureChanged(TreeModelEvent event) { process(event, EventType.StructureChanged); }
    @Override public void treeNodesChanged(TreeModelEvent event) { process(event, EventType.NodesChanged); }
    @Override public void treeNodesInserted(TreeModelEvent event) { process(event, EventType.NodesInserted); }
    @Override public void treeNodesRemoved(TreeModelEvent event) { process(event, EventType.NodesRemoved); }
}

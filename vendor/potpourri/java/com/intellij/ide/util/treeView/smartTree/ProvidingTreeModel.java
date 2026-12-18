package com.intellij.ide.util.treeView.smartTree;

import java.util.Collection;

public interface ProvidingTreeModel extends TreeModel {
    Collection<NodeProvider<?>> getNodeProviders();
    boolean isEnabled(NodeProvider<?> provider);
}

package com.intellij.util.containers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import javax.swing.tree.TreeNode;

public final class JBTreeTraverser<T extends TreeNode> {
    private final T root;

    public JBTreeTraverser(T root) { this.root = root; }

    public JBIterable<T> postOrderDfsTraversal() {
        var order = new ArrayList<T>();
        if (root == null) return JBIterable.from(order);
        var visited = Collections.newSetFromMap(new IdentityHashMap<TreeNode, Boolean>());
        var remaining = new ArrayDeque<T>();
        remaining.push(root);
        while (!remaining.isEmpty()) {
            T node = remaining.pop();
            if (!visited.add(node) || visited.size() > 4096)
                throw new IllegalStateException("Tree traversal exceeds its limit or contains a cycle");
            order.add(node);
            for (int index = 0; index < node.getChildCount(); index++) {
                @SuppressWarnings("unchecked") T child = (T) node.getChildAt(index);
                remaining.push(child);
            }
        }
        Collections.reverse(order);
        return JBIterable.from(order);
    }

    public <E extends TreeNode> JBIterable<E> filter(Class<E> type) {
        var order = new ArrayList<E>();
        for (T node : postOrderDfsTraversal()) if (type.isInstance(node)) order.add(type.cast(node));
        return JBIterable.from(order);
    }
}

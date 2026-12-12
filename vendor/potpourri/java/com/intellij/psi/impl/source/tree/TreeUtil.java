package com.intellij.psi.impl.source.tree;

import com.intellij.lang.ASTNode;
import com.intellij.psi.tree.TokenSet;
import java.util.Objects;

public final class TreeUtil {
    private TreeUtil() {}

    public static ASTNode findParent(ASTNode node, TokenSet types) {
        Objects.requireNonNull(node);
        Objects.requireNonNull(types);
        for (ASTNode parent = node.getTreeParent(); parent != null; parent = parent.getTreeParent()) {
            if (types.contains(parent.getElementType())) return parent;
        }
        return null;
    }
}

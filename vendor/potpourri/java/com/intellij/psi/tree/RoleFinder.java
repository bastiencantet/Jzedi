package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;

@FunctionalInterface
public interface RoleFinder {
    ASTNode findChild(ASTNode parent);
}

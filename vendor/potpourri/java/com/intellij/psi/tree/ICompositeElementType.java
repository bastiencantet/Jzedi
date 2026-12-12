package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;

public interface ICompositeElementType {
    ASTNode createCompositeNode();
}

package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;

public interface ILazyParseableElementTypeBase {
    ASTNode parseContents(ASTNode chameleon);

    default boolean reuseCollapsedTokens() {
        return false;
    }
}

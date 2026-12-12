package com.intellij.extapi.psi;

import com.intellij.lang.ASTNode;
import java.util.Objects;

public class ASTWrapperPsiElement extends ASTDelegatePsiElement {
    private final ASTNode node;

    public ASTWrapperPsiElement(ASTNode node) { this.node = Objects.requireNonNull(node); }

    @Override public ASTNode getNode() { return node; }
    @Override public String toString() { return getClass().getSimpleName() + "(" + node.getElementType() + ")"; }
}

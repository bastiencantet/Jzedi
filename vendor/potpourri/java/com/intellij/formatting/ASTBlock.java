package com.intellij.formatting;

import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;

public interface ASTBlock extends Block {
    ASTNode getNode();
    static ASTNode getNode(Block block) { return block instanceof ASTBlock ast ? ast.getNode() : null; }
    static IElementType getElementType(Block block) { var node = getNode(block); return node == null ? null : node.getElementType(); }
    static PsiElement getPsiElement(Block block) { var node = getNode(block); return node == null ? null : node.getPsi(); }
}

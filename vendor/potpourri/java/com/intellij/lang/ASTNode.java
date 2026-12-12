package com.intellij.lang;

import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import com.intellij.openapi.util.TextRange;

public interface ASTNode {
    IElementType getElementType();
    PsiElement getPsi();
    String getText();
    default CharSequence getChars() { return getText(); }
    default ASTNode getTreeParent() { return null; }
    default ASTNode getFirstChildNode() { return null; }
    default ASTNode getTreeNext() { return null; }
    default ASTNode getTreePrev() { return null; }
    default ASTNode getLastChildNode() {
        var node = getFirstChildNode();
        if (node == null) return null;
        while (node.getTreeNext() != null) node = node.getTreeNext();
        return node;
    }
    default ASTNode[] getChildren(TokenSet types) {
        var result = new java.util.ArrayList<ASTNode>();
        for (var node = getFirstChildNode(); node != null; node = node.getTreeNext()) {
            if (types == null || types.contains(node.getElementType())) result.add(node);
        }
        return result.toArray(ASTNode[]::new);
    }
    default ASTNode findChildByType(IElementType type) { return findChildByType(type, null); }
    default ASTNode findChildByType(IElementType type, ASTNode from) {
        for (var node = from == null ? getFirstChildNode() : from; node != null; node = node.getTreeNext())
            if (node.getElementType() == type) return node;
        return null;
    }
    default ASTNode findChildByType(TokenSet types) { return findChildByType(types, null); }
    default ASTNode findChildByType(TokenSet types, ASTNode from) {
        for (var node = from == null ? getFirstChildNode() : from; node != null; node = node.getTreeNext())
            if (types.contains(node.getElementType())) return node;
        return null;
    }
    default int getStartOffsetInParent() {
        var parent = getTreeParent();
        return parent == null ? 0 : getStartOffset() - parent.getStartOffset();
    }
    TextRange getTextRange();
    int getTextLength();
    int getStartOffset();
}

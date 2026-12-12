package com.intellij.lang;

import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;
import com.intellij.openapi.util.TextRange;

public interface ASTNode {
    IElementType getElementType();
    PsiElement getPsi();
    String getText();
    default CharSequence getChars() { return getText(); }
    default ASTNode getTreeParent() { return null; }
    default ASTNode getFirstChildNode() { return null; }
    default ASTNode getTreeNext() { return null; }
    TextRange getTextRange();
    int getTextLength();
    int getStartOffset();
}

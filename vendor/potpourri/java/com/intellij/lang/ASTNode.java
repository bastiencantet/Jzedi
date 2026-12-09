package com.intellij.lang;

import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;
import com.intellij.openapi.util.TextRange;

public interface ASTNode {
    IElementType getElementType();
    PsiElement getPsi();
    String getText();
    TextRange getTextRange();
    int getTextLength();
    int getStartOffset();
}

package com.intellij.psi;

import com.intellij.psi.tree.IElementType;

public interface PsiComment extends PsiElement {
    IElementType getTokenType();
}

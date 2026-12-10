package com.intellij.psi;

import com.intellij.openapi.util.TextRange;

public interface PsiReference {
    PsiReference[] EMPTY_ARRAY = new PsiReference[0];
    PsiElement getElement();
    TextRange getRangeInElement();
    PsiElement resolve();
}

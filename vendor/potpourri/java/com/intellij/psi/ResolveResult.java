package com.intellij.psi;

public interface ResolveResult {
    ResolveResult[] EMPTY_ARRAY = new ResolveResult[0];

    PsiElement getElement();
    boolean isValidResult();
}

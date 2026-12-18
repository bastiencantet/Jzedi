package com.intellij.psi.util;

import com.intellij.psi.PsiElement;

@FunctionalInterface
public interface PsiElementFilter {
    boolean isAccepted(PsiElement element);
}

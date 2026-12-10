package com.intellij.psi.search;

import com.intellij.psi.PsiElement;

@FunctionalInterface
public interface PsiElementProcessor<T extends PsiElement> {
    boolean execute(T element);
}

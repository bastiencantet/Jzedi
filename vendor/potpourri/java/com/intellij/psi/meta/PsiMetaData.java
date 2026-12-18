package com.intellij.psi.meta;

import com.intellij.psi.PsiElement;

public interface PsiMetaData {
    PsiElement getDeclaration();
    String getName(PsiElement context);
    String getName();
    void init(PsiElement element);
    default Object[] getDependencies() { return getDependences(); }
    default Object[] getDependences() { return new Object[0]; }
}

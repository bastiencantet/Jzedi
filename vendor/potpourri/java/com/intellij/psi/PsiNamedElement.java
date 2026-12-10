package com.intellij.psi;

public interface PsiNamedElement extends PsiElement {
    String getName();
    default PsiElement setName(String name) { throw new UnsupportedOperationException("Renaming PSI is unavailable"); }
}

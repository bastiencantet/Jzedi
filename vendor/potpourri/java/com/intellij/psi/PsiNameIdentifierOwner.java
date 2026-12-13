package com.intellij.psi;

public interface PsiNameIdentifierOwner extends PsiNamedElement {
    PsiElement getNameIdentifier();

    default PsiElement getIdentifyingElement() { return getNameIdentifier(); }
}

package com.intellij.psi;

public interface PsiFile extends PsiElement {
    String getName();
    default PsiFile getOriginalFile() { return this; }
}

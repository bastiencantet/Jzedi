package com.intellij.psi;

public class PsiInvalidElementAccessException extends RuntimeException {
    public PsiInvalidElementAccessException(PsiElement element) {
        super("PSI element no longer belongs to a valid file");
    }
}

package com.intellij.psi;

import com.intellij.model.psi.PsiExternalReferenceHost;

public interface PsiLiteralValue extends PsiElement, PsiExternalReferenceHost {
    Object getValue();
}

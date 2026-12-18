package com.intellij.psi;

public interface HintedReferenceHost extends PsiElement {
    PsiReference[] getReferences(PsiReferenceService.Hints hints);
    boolean shouldAskParentForReferences(PsiReferenceService.Hints hints);
}

package com.intellij.psi;

import com.intellij.util.ProcessingContext;

public abstract class PsiReferenceProvider {
    public abstract PsiReference[] getReferencesByElement(PsiElement element, ProcessingContext context);
    public boolean acceptsHints(PsiElement element, PsiReferenceService.Hints hints) {
        return hints.target == null || acceptsTarget(hints.target);
    }
    public boolean acceptsTarget(PsiElement target) { return true; }
}

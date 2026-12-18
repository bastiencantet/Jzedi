package com.intellij.codeInspection;

import com.intellij.psi.PsiElement;

public interface BatchSuppressableTool {
    boolean isSuppressedFor(PsiElement element);
    SuppressQuickFix[] getBatchSuppressActions(PsiElement element);
}

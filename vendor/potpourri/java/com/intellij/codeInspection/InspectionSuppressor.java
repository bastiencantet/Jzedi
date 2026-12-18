package com.intellij.codeInspection;

import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.psi.PsiElement;

public interface InspectionSuppressor extends PossiblyDumbAware {
    boolean isSuppressedFor(PsiElement element, String toolId);
    SuppressQuickFix[] getSuppressActions(PsiElement element, String toolId);
}

package com.intellij.codeInspection;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;

public interface SuppressQuickFix extends LocalQuickFix {
    SuppressQuickFix[] EMPTY_ARRAY = new SuppressQuickFix[0];

    boolean isAvailable(Project project, PsiElement element);
    boolean isSuppressAll();
    default int getPriority() { return 0; }
}

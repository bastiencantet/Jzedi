package com.intellij.psi;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.templateLanguages.OuterLanguageElement;

public abstract class PsiElementVisitor {
    public static final PsiElementVisitor EMPTY_VISITOR = new PsiElementVisitor() {};

    public void visitElement(PsiElement element) { ProgressManager.checkCanceled(); }
    public void visitFile(PsiFile file) { visitElement(file); }
    public void visitComment(PsiComment comment) { visitElement(comment); }
    public void visitOuterLanguageElement(OuterLanguageElement element) { visitElement(element); }
    public void visitErrorElement(PsiErrorElement error) { visitElement(error); }
    public void visitDirectory(PsiDirectory directory) { visitElement(directory); }
}

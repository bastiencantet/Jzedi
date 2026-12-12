package com.intellij.psi;

import com.intellij.openapi.progress.ProgressManager;

public abstract class PsiElementVisitor {
    public static final PsiElementVisitor EMPTY_VISITOR = new PsiElementVisitor() {};

    public void visitElement(PsiElement element) { ProgressManager.checkCanceled(); }
    public void visitFile(PsiFile file) { visitElement(file); }
    public void visitComment(PsiComment comment) { visitElement(comment); }
    public void visitErrorElement(PsiErrorElement error) { visitElement(error); }
    public void visitDirectory(PsiDirectory directory) { visitElement(directory); }
}

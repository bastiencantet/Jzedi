package com.intellij.psi;

public abstract class PsiRecursiveElementVisitor extends PsiElementVisitor implements PsiRecursiveVisitor {
    private final boolean visitAllFileRoots;

    protected PsiRecursiveElementVisitor() { this(false); }
    protected PsiRecursiveElementVisitor(boolean visitAllFileRoots) { this.visitAllFileRoots = visitAllFileRoots; }

    @Override public void visitElement(PsiElement element) {
        super.visitElement(element);
        element.acceptChildren(this);
    }

    @Override public void visitFile(PsiFile file) {
        if (visitAllFileRoots && file.getViewProvider().getPsi(file.getViewProvider().getBaseLanguage()) == file) {
            for (var root : file.getPsiRoots()) visitElement(root);
        } else {
            visitElement(file);
        }
    }
}

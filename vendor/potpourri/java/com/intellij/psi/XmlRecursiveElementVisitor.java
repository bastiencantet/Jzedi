package com.intellij.psi;

public class XmlRecursiveElementVisitor extends XmlElementVisitor implements PsiRecursiveVisitor {
    private final boolean allRoots;

    public XmlRecursiveElementVisitor() { this(false); }
    public XmlRecursiveElementVisitor(boolean allRoots) { this.allRoots = allRoots; }

    @Override public void visitElement(PsiElement element) { element.acceptChildren(this); }

    @Override public void visitFile(PsiFile file) {
        if (allRoots && file.getViewProvider().getPsi(file.getViewProvider().getBaseLanguage()) == file) {
            for (var root : file.getPsiRoots()) visitElement(root);
        } else visitElement(file);
    }
}

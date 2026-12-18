package com.intellij.psi;

import java.util.ArrayDeque;

public abstract class PsiRecursiveElementWalkingVisitor extends PsiElementVisitor implements PsiRecursiveVisitor {
    private final boolean visitAllFileRoots;
    private boolean walking;
    private boolean descend;
    private boolean stopped;

    protected PsiRecursiveElementWalkingVisitor() { this(false); }
    protected PsiRecursiveElementWalkingVisitor(boolean visitAllFileRoots) { this.visitAllFileRoots = visitAllFileRoots; }

    @Override public void visitElement(PsiElement element) {
        super.visitElement(element);
        if (walking) {
            descend = true;
            return;
        }
        walking = true;
        stopped = false;
        try {
            walk(element);
        } finally {
            walking = false;
            descend = false;
        }
    }

    private void walk(PsiElement root) {
        var parents = new ArrayDeque<PsiElement>();
        var element = root;
        boolean visitChildren = true;
        while (!stopped) {
            var child = visitChildren ? element.getFirstChild() : null;
            if (child != null) {
                parents.push(element);
                element = child;
            } else {
                elementFinished(element);
                if (element == root || stopped) break;
                var sibling = element.getNextSibling();
                if (sibling == null) {
                    element = parents.pop();
                    visitChildren = false;
                    continue;
                }
                element = sibling;
            }
            descend = false;
            element.accept(this);
            visitChildren = descend;
        }
    }

    protected void elementFinished(PsiElement element) {}
    public void stopWalking() { stopped = true; }

    @Override public void visitFile(PsiFile file) {
        if (!walking && visitAllFileRoots && file.getViewProvider().getPsi(file.getViewProvider().getBaseLanguage()) == file) {
            for (var root : file.getPsiRoots()) {
                visitElement(root);
                if (stopped) break;
            }
        } else visitElement(file);
    }
}

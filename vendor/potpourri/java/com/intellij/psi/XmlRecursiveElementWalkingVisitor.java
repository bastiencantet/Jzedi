package com.intellij.psi;

import java.util.ArrayDeque;

public class XmlRecursiveElementWalkingVisitor extends XmlElementVisitor implements PsiRecursiveVisitor {
    private final boolean allRoots;
    private boolean walking;
    private boolean descend;
    private boolean stopped;

    public XmlRecursiveElementWalkingVisitor() { this(false); }
    public XmlRecursiveElementWalkingVisitor(boolean allRoots) { this.allRoots = allRoots; }

    @Override public void visitElement(PsiElement element) {
        if (walking) {
            descend = true;
            return;
        }
        walking = true;
        stopped = false;
        try {
            var pending = new ArrayDeque<PsiElement>();
            addChildren(pending, element);
            while (!stopped && !pending.isEmpty()) {
                var child = pending.pop();
                descend = false;
                child.accept(this);
                if (descend) addChildren(pending, child);
            }
        } finally {
            descend = false;
            walking = false;
        }
    }

    private static void addChildren(ArrayDeque<PsiElement> pending, PsiElement element) {
        var children = element.getChildren();
        for (int i = children.length - 1; i >= 0; i--) pending.push(children[i]);
    }

    @Override public void visitFile(PsiFile file) {
        if (!walking && allRoots && file.getViewProvider().getPsi(file.getViewProvider().getBaseLanguage()) == file) {
            for (var root : file.getPsiRoots()) {
                visitElement(root);
                if (stopped) break;
            }
        } else visitElement(file);
    }

    public void stopWalking() { stopped = true; }
}

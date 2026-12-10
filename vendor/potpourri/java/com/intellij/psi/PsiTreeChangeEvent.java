package com.intellij.psi;

public final class PsiTreeChangeEvent extends java.util.EventObject {
    private final PsiFile file;

    PsiTreeChangeEvent(PsiManager source, PsiFile file) {
        super(source);
        this.file = file;
    }

    public PsiFile getFile() { return file; }
}

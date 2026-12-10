package com.intellij.psi;

public interface PsiFile extends PsiElement {
    String getName();
    default com.intellij.openapi.vfs.VirtualFile getVirtualFile() { return null; }
    default PsiFile getOriginalFile() { return this; }
    default FileViewProvider getViewProvider() {
        return language -> isValid() && language == getLanguage() ? this : null;
    }
}

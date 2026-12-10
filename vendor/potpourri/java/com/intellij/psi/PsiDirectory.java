package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;

/** PSI for a directory supplied by the action context. */
public interface PsiDirectory extends PsiElement {
    PsiDirectory[] EMPTY_ARRAY = new PsiDirectory[0];

    VirtualFile getVirtualFile();
}

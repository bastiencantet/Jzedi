package com.intellij.psi.util;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;

public final class PsiUtilCore {
    private PsiUtilCore() {}

    public static VirtualFile getVirtualFile(PsiElement element) {
        if (element == null || !element.isValid()) return null;
        var file = element instanceof PsiFile psiFile ? psiFile : element.getContainingFile();
        return file == null ? null : file.getVirtualFile();
    }
}

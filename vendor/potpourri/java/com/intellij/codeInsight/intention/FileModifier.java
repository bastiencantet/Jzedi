package com.intellij.codeInsight.intention;

import com.intellij.openapi.application.WriteActionAware;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;

public interface FileModifier extends WriteActionAware {
    default PsiElement getElementToMakeWritable(PsiFile file) {
        return startInWriteAction() ? file : null;
    }

    default FileModifier getFileModifierForPreview(PsiFile file) { return null; }
}

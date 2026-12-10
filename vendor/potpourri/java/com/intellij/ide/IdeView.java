package com.intellij.ide;

import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;

/** The action context's view of selected directories and PSI elements. */
public interface IdeView {
    PsiDirectory[] getDirectories();
    PsiDirectory getOrChooseDirectory();
    void selectElement(PsiElement element);
}

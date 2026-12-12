package com.intellij.util.gist;

import com.intellij.psi.PsiFile;

@FunctionalInterface
public interface PsiFileGist<Data> {
    Data getFileData(PsiFile file);
}

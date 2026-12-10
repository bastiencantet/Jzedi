package com.intellij.psi;

import com.intellij.lang.Language;

public interface FileViewProvider {
    PsiFile getPsi(Language language);
}

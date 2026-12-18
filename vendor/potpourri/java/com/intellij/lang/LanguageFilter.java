package com.intellij.lang;

import com.intellij.psi.PsiFile;

public interface LanguageFilter {
    boolean isRelevantForFile(PsiFile file);
    Language getLanguage();
}

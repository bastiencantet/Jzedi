package com.intellij.codeInsight.template;

import com.intellij.openapi.editor.Document;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;

public interface Result {
    boolean equalsToText(String text, PsiElement context);
    String toString();
    void handleFocused(PsiFile file, Document document, int startOffset, int endOffset);
}

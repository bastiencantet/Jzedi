package com.intellij.codeInsight.template;

import com.intellij.openapi.editor.Document;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public class TextResult implements Result {
    private final String text;

    public TextResult(String text) { this.text = Objects.requireNonNull(text); }
    public String getText() { return text; }
    @Override public boolean equalsToText(String other, PsiElement context) { return text.equals(other); }
    @Override public String toString() { return text; }
    @Override public void handleFocused(PsiFile file, Document document, int startOffset, int endOffset) {}
}

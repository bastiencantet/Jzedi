package com.intellij.psi;

import com.intellij.openapi.util.TextRange;

public interface ElementManipulator<T extends PsiElement> {
    T handleContentChange(T element, TextRange range, String content);
    T handleContentChange(T element, String content);
    TextRange getRangeInElement(T element);
}

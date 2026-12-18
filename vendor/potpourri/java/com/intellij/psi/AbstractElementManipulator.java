package com.intellij.psi;

import com.intellij.openapi.util.TextRange;

public abstract class AbstractElementManipulator<T extends PsiElement> implements ElementManipulator<T> {
    @Override public T handleContentChange(T element, String content) {
        return handleContentChange(element, getRangeInElement(element), content);
    }
    @Override public TextRange getRangeInElement(T element) { return new TextRange(0, element.getTextLength()); }
}

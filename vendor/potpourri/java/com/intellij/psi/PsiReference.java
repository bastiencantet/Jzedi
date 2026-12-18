package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import com.intellij.util.ArrayFactory;
import com.intellij.util.IncorrectOperationException;

public interface PsiReference {
    PsiReference[] EMPTY_ARRAY = new PsiReference[0];
    ArrayFactory<PsiReference> ARRAY_FACTORY = PsiReference[]::new;

    PsiElement getElement();
    TextRange getRangeInElement();
    PsiElement resolve();
    default TextRange getAbsoluteRange() { return getElement().getTextRange().cutOut(getRangeInElement()); }
    default String getCanonicalText() { return getRangeInElement().substring(getElement().getText()); }
    default boolean isReferenceTo(PsiElement element) {
        var target = resolve();
        if (target == null || element == null) return false;
        var manager = getElement().getManager();
        return manager == null ? target == element : manager.areElementsEquivalent(target, element);
    }
    default PsiElement handleElementRename(String newName) { throw new IncorrectOperationException("The reference cannot be renamed"); }
    default PsiElement bindToElement(PsiElement element) { throw new IncorrectOperationException("The reference cannot be rebound"); }
    default Object[] getVariants() { return new Object[0]; }
    default boolean isSoft() { return false; }
}

package com.intellij.psi;

import com.intellij.openapi.util.TextRange;

public abstract class PsiPolyVariantReferenceBase<T extends PsiElement> extends PsiReferenceBase<T> implements PsiPolyVariantReference {
    public PsiPolyVariantReferenceBase(T element) { super(element); }
    public PsiPolyVariantReferenceBase(T element, TextRange range) { super(element, range); }
    public PsiPolyVariantReferenceBase(T element, TextRange range, boolean soft) { super(element, range, soft); }
    public PsiPolyVariantReferenceBase(T element, boolean soft) { super(element, soft); }

    @Override public PsiElement resolve() {
        var results = multiResolve(false);
        return results.length == 1 && results[0].isValidResult() ? results[0].getElement() : null;
    }

    @Override public boolean isReferenceTo(PsiElement element) {
        var manager = getElement().getManager();
        for (var result : multiResolve(false)) {
            if (result.isValidResult() && (manager == null ? result.getElement() == element
                    : manager.areElementsEquivalent(result.getElement(), element))) return true;
        }
        return false;
    }
}

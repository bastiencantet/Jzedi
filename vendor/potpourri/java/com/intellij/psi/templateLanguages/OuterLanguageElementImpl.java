package com.intellij.psi.templateLanguages;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.impl.source.tree.LeafPsiElement;
import com.intellij.psi.tree.IElementType;

public class OuterLanguageElementImpl extends LeafPsiElement implements OuterLanguageElement {
    public OuterLanguageElementImpl(IElementType type, CharSequence content) {
        super(type, content);
    }

    @Override public void accept(PsiElementVisitor visitor) {
        visitor.visitOuterLanguageElement(this);
    }
}

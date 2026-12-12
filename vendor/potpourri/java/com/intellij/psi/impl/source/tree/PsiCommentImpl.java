package com.intellij.psi.impl.source.tree;

import com.intellij.psi.PsiComment;
import com.intellij.psi.tree.IElementType;

public class PsiCommentImpl extends LeafPsiElement implements PsiComment {
    public PsiCommentImpl(IElementType type, CharSequence text) {
        super(type, text);
    }

    @Override public IElementType getTokenType() {
        return getElementType();
    }
}

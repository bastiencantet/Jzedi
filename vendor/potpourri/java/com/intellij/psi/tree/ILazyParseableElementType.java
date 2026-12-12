package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.psi.PsiElement;

public class ILazyParseableElementType extends IElementType {
    public ILazyParseableElementType(String name) { this(name, null); }
    public ILazyParseableElementType(String name, Language language) { this(name, language, true); }
    public ILazyParseableElementType(String name, Language language, boolean register) {
        super(name, language, register);
    }

    public ASTNode parseContents(ASTNode chameleon) {
        return doParseContents(chameleon, chameleon.getPsi());
    }

    protected ASTNode doParseContents(ASTNode chameleon, PsiElement context) {
        throw new UnsupportedOperationException("Parser requires a PSI builder for " + getLanguage().getID());
    }

    protected Language getLanguageForParser(PsiElement context) {
        return getLanguage();
    }
}

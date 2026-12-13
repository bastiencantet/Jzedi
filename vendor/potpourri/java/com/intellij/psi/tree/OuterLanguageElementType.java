package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.psi.templateLanguages.OuterLanguageElementImpl;

public class OuterLanguageElementType extends IElementType implements ILeafElementType {
    public OuterLanguageElementType(String name, Language language) {
        this(name, language, true);
    }

    protected OuterLanguageElementType(String name, Language language, boolean register) {
        super(name, language, register);
    }

    @Override public ASTNode createLeafNode(CharSequence text) {
        return new OuterLanguageElementImpl(this, text);
    }
}

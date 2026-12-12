package com.intellij.lang;

import com.intellij.psi.tree.IElementType;

public interface LightPsiParser {
    void parseLight(IElementType root, PsiBuilder builder);
}

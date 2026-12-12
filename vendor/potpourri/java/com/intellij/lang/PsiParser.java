package com.intellij.lang;

import com.intellij.psi.tree.IElementType;

public interface PsiParser {
    ASTNode parse(IElementType root, PsiBuilder builder);
}

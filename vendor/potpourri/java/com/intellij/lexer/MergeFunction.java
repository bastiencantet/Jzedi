package com.intellij.lexer;

import com.intellij.psi.tree.IElementType;

@FunctionalInterface
public interface MergeFunction {
    IElementType merge(IElementType firstToken, Lexer remaining);
}

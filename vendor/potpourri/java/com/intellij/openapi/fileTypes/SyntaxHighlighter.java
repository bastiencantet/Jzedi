package com.intellij.openapi.fileTypes;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.psi.tree.IElementType;

public interface SyntaxHighlighter {
    Lexer getHighlightingLexer();
    TextAttributesKey[] getTokenHighlights(IElementType tokenType);
}

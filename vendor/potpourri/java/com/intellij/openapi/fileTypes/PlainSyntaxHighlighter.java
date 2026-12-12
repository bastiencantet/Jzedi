package com.intellij.openapi.fileTypes;

import com.intellij.lexer.EmptyLexer;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.HighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.psi.tree.IElementType;

public class PlainSyntaxHighlighter implements SyntaxHighlighter {
    @Override public Lexer getHighlightingLexer() {
        return new EmptyLexer();
    }

    @Override public TextAttributesKey[] getTokenHighlights(IElementType tokenType) {
        return new TextAttributesKey[] { HighlighterColors.TEXT };
    }
}

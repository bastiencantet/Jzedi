package com.intellij.openapi.fileTypes;

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.psi.tree.IElementType;

public interface SyntaxHighlighter {
    SyntaxHighlighterProvider PROVIDER = (fileType, project, file) -> fileType instanceof LanguageFileType languageType
            ? SyntaxHighlighterFactory.getSyntaxHighlighter(languageType.getLanguage(), project, file)
            : new PlainSyntaxHighlighter();
    Lexer getHighlightingLexer();
    TextAttributesKey[] getTokenHighlights(IElementType tokenType);
}

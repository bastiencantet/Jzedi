package com.intellij.formatting;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;

public interface FormattingDocumentModel {
    int getLineNumber(int offset);
    int getLineStartOffset(int line);
    CharSequence getText(TextRange range);
    int getTextLength();
    Document getDocument();
    boolean containsWhiteSpaceSymbolsOnly(int start, int end);
    CharSequence adjustWhiteSpaceIfNecessary(CharSequence text, int start, int end, ASTNode node, boolean changed);
}

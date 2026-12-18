package com.intellij.openapi.editor.highlighter;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.psi.tree.IElementType;

public interface HighlighterIterator {
    TextAttributes getTextAttributes();
    default TextAttributesKey[] getTextAttributesKeys() { return TextAttributesKey.EMPTY_ARRAY; }
    int getStart();
    int getEnd();
    IElementType getTokenType();
    void advance();
    void retreat();
    boolean atEnd();
    Document getDocument();
}

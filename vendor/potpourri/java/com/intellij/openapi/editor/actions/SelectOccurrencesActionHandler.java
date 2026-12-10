package com.intellij.openapi.editor.actions;

import com.intellij.find.FindModel;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.actionSystem.EditorActionHandler;
import com.intellij.openapi.util.TextRange;

public abstract class SelectOccurrencesActionHandler extends EditorActionHandler {
    protected static TextRange getSelectionRange(Editor editor, Caret caret) {
        if (caret.hasSelection()) return new TextRange(caret.getSelectionStart(), caret.getSelectionEnd());
        String text = editor.getDocument().getText();
        int start = caret.getOffset(), end = start;
        while (start > 0 && Character.isUnicodeIdentifierPart(text.codePointBefore(start)))
            start = text.offsetByCodePoints(start, -1);
        while (end < text.length() && Character.isUnicodeIdentifierPart(text.codePointAt(end)))
            end = text.offsetByCodePoints(end, 1);
        return start == end ? null : new TextRange(start, end);
    }
    protected static void setSelection(Editor editor, Caret caret, TextRange range) {
        caret.setSelection(range.getStartOffset(), range.getEndOffset());
    }
    protected static FindModel getFindModel(String text, boolean wholeWords) {
        var model = new FindModel();
        model.setStringToFind(text);
        model.setCaseSensitive(true);
        model.setWholeWordsOnly(wholeWords);
        return model;
    }
}

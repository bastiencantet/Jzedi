package com.intellij.openapi.editor.actions;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.actionSystem.*;

/** Expand a selection using lexical boundaries available without a language parser. */
public final class SelectWordAction extends EditorAction {
    public SelectWordAction() {
        super(new EditorActionHandler.ForEachCaret() {
            @Override protected void doExecute(Editor editor, Caret caret, DataContext context) {
                expand(editor, caret);
            }
        });
        getTemplatePresentation().setText("Extend Selection");
    }

    private static boolean word(int code) {
        return Character.isUnicodeIdentifierPart(code) && !Character.isIdentifierIgnorable(code);
    }
    private static boolean mark(int code) {
        int kind = Character.getType(code);
        return kind == Character.NON_SPACING_MARK || kind == Character.COMBINING_SPACING_MARK
            || kind == Character.ENCLOSING_MARK;
    }
    private static boolean boundary(String text, int at, int end) {
        int left = text.codePointBefore(at), right = text.codePointAt(at);
        if (mark(right)) return false;
        int previous = at - Character.charCount(left);
        while (previous > 0 && mark(left)) {
            left = text.codePointBefore(previous);
            previous -= Character.charCount(left);
        }
        if (left == '_' || right == '_') return left != right;
        if (Character.isDigit(left) != Character.isDigit(right)) return true;
        if (!Character.isUpperCase(right)) return false;
        int next = at + Character.charCount(right);
        return Character.isLowerCase(left) || (Character.isUpperCase(left)
            && next < end && Character.isLowerCase(text.codePointAt(next)));
    }

    private static void expand(Editor editor, Caret caret) {
        Document document = editor.getDocument();
        String text = document.getText();
        int start = caret.getSelectionStart(), end = caret.getSelectionEnd();
        if (text.isEmpty()) return;
        int point = start;
        if (point > 0 && (point == text.length() || !word(text.codePointAt(point)))
                && word(text.codePointBefore(point))) point = text.offsetByCodePoints(point, -1);
        if (point < text.length() && word(text.codePointAt(point))) {
            int from = point, to = point;
            while (from > 0 && word(text.codePointBefore(from))) from = text.offsetByCodePoints(from, -1);
            while (to < text.length() && word(text.codePointAt(to))) to = text.offsetByCodePoints(to, 1);
            if (start == end && editor.getSettings().isCamelWords()) {
                int left = point, right = text.offsetByCodePoints(point, 1);
                while (left > from && !boundary(text, left, to)) left = text.offsetByCodePoints(left, -1);
                while (right < to && !boundary(text, right, to)) right = text.offsetByCodePoints(right, 1);
                caret.setSelection(left, right);
                return;
            }
            if (end <= to && (start > from || end < to)) {
                caret.setSelection(from, to);
                return;
            }
        } else if (start == end && point < text.length()) {
            caret.setSelection(point, text.offsetByCodePoints(point, 1));
            return;
        }
        int first = document.getLineStartOffset(document.getLineNumber(start));
        int last = document.getLineEndOffset(document.getLineNumber(end));
        if (first < start || last > end) caret.setSelection(first, last);
        else caret.setSelection(0, text.length());
    }
}

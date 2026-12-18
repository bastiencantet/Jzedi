package com.intellij.diff.util;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;

public class LineCol {
    public final int line;
    public final int column;

    public LineCol(int line) { this(line, 0); }
    public LineCol(int line, int column) { this.line = line; this.column = column; }

    public static LineCol fromOffset(Document document, int offset) {
        if (offset > document.getTextLength()) {
            int line = Math.max(0, document.getLineCount() - 1);
            return new LineCol(line, Math.min(offset, document.getTextLength()) - document.getLineStartOffset(line));
        }
        int line = document.getLineNumber(offset);
        return new LineCol(line, Math.min(offset, document.getTextLength()) - document.getLineStartOffset(line));
    }

    public static LineCol fromCaret(Editor editor) {
        return fromOffset(editor.getDocument(), editor.getCaretModel().getOffset());
    }

    public static int toOffset(Document document, LineCol value) { return value.toOffset(document); }
    public static int toOffset(Document document, int line, int column) {
        return new LineCol(line, column).toOffset(document);
    }

    public int toOffset(Document document) {
        if (line >= document.getLineCount()) return document.getTextLength();
        return Math.min(document.getLineStartOffset(line) + column, document.getLineEndOffset(line));
    }

    public int toOffset(Editor editor) { return toOffset(editor.getDocument()); }
    @Override public boolean equals(Object other) {
        return other instanceof LineCol position && position.line == line && position.column == column;
    }
    @Override public int hashCode() { return 31 * line + column; }
    @Override public String toString() { return "{ line: " + line + ", column: " + column + " }"; }
}

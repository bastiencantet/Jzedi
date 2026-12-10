package com.intellij.openapi.editor;

import com.intellij.openapi.util.UserDataHolderEx;

public interface Caret extends UserDataHolderEx, com.intellij.openapi.Disposable {
    Editor getEditor();
    int getOffset();
    void moveToOffset(int offset);
    void setSelection(int start, int end);
    void removeSelection();
    default void selectLineAtCaret() {
        Document document = getEditor().getDocument();
        int line = document.getLineNumber(getOffset());
        int end = document.getLineEndOffset(line) + document.getLineSeparatorLength(line);
        setSelection(document.getLineStartOffset(line), end);
    }
    default LogicalPosition getLogicalPosition() { return getEditor().offsetToLogicalPosition(getOffset()); }
    default VisualPosition getVisualPosition() { return getEditor().offsetToVisualPosition(getOffset()); }
    default void moveToLogicalPosition(LogicalPosition position) { moveToOffset(getEditor().logicalPositionToOffset(position)); }
    default void moveToVisualPosition(VisualPosition position) { moveToLogicalPosition(getEditor().visualToLogicalPosition(position)); }
    int getLeadSelectionOffset();
    default boolean isValid() { return !getEditor().isDisposed(); }
    default boolean hasSelection() { return getOffset() != getLeadSelectionOffset(); }
    default int getSelectionStart() { return Math.min(getOffset(), getLeadSelectionOffset()); }
    default int getSelectionEnd() { return Math.max(getOffset(), getLeadSelectionOffset()); }
    default String getSelectedText() {
        return hasSelection() ? getEditor().getDocument().getText().substring(getSelectionStart(), getSelectionEnd()) : null;
    }
}

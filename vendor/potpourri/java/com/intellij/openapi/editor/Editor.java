package com.intellij.openapi.editor;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.VirtualFile;

public interface Editor extends UserDataHolder {
    Document getDocument();
    Project getProject();
    VirtualFile getVirtualFile();
    CaretModel getCaretModel();
    SelectionModel getSelectionModel();
    default boolean isColumnMode() { return false; }
    default boolean isViewer() { return !getDocument().isWritable(); }
    default LogicalPosition offsetToLogicalPosition(int offset) {
        var doc = getDocument();
        int line = doc.getLineNumber(offset);
        return new LogicalPosition(line, offset - doc.getLineStartOffset(line));
    }
    default int logicalPositionToOffset(LogicalPosition position) {
        var doc = getDocument();
        if (position.line >= doc.getLineCount()) return doc.getTextLength();
        int start = doc.getLineStartOffset(position.line);
        return start + Math.min(position.column, doc.getLineEndOffset(position.line) - start);
    }
    default boolean isDisposed() { return false; }
}

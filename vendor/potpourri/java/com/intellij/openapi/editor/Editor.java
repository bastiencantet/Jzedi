package com.intellij.openapi.editor;

import com.intellij.openapi.editor.impl.DocumentMarkupModel;
import com.intellij.openapi.editor.event.EditorMouseMotionListener;
import com.intellij.openapi.editor.markup.MarkupModel;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.VirtualFile;

public interface Editor extends UserDataHolder {
    default FoldingModel getFoldingModel() { return com.intellij.openapi.editor.impl.EditorFolding.get(this); }
    Document getDocument();
    default com.intellij.openapi.editor.highlighter.EditorHighlighter getHighlighter() {
        return com.intellij.openapi.editor.impl.EditorHighlighterSupport.get(this);
    }
    default MarkupModel getMarkupModel() {
        return DocumentMarkupModel.forDocument(getDocument(), getProject(), true);
    }
    EditorSettings getSettings();
    default javax.swing.JComponent getComponent() { return getContentComponent(); }
    default com.intellij.openapi.editor.colors.EditorColorsScheme getColorsScheme() {
        return com.intellij.openapi.editor.colors.EditorColorsManager.getInstance().getGlobalScheme();
    }
    javax.swing.JComponent getContentComponent();
    Project getProject();
    VirtualFile getVirtualFile();
    CaretModel getCaretModel();
    SelectionModel getSelectionModel();
    ScrollingModel getScrollingModel();
    default boolean isOneLineMode() { return false; }
    default boolean isColumnMode() { return false; }
    default javax.swing.JComponent getHeaderComponent() { return null; }
    default void addEditorMouseMotionListener(EditorMouseMotionListener listener) {
        throw new UnsupportedOperationException("The editor has no mouse input surface");
    }
    default void removeEditorMouseMotionListener(EditorMouseMotionListener listener) {
        throw new UnsupportedOperationException("The editor has no mouse input surface");
    }
    default void addEditorMouseMotionListener(EditorMouseMotionListener listener,
                                               com.intellij.openapi.Disposable parent) {
        addEditorMouseMotionListener(listener);
        try {
            com.intellij.openapi.util.Disposer.register(parent, () -> removeEditorMouseMotionListener(listener));
        } catch (RuntimeException failure) {
            removeEditorMouseMotionListener(listener);
            throw failure;
        }
    }
    default LogicalPosition xyToLogicalPosition(java.awt.Point point) {
        throw new UnsupportedOperationException("The editor has no visual coordinates");
    }
    default void setHeaderComponent(javax.swing.JComponent header) {
        if (header != null) throw new UnsupportedOperationException("The editor does not support a header");
    }

    default boolean isViewer() { return !getDocument().isWritable(); }
    // A snapshot has no folds, soft wrapping or font metrics.
    default VisualPosition logicalToVisualPosition(LogicalPosition position) {
        return new VisualPosition(position.line, position.column);
    }
    default LogicalPosition visualToLogicalPosition(VisualPosition position) {
        return new LogicalPosition(position.line, position.column);
    }
    default VisualPosition offsetToVisualPosition(int offset) {
        return logicalToVisualPosition(offsetToLogicalPosition(offset));
    }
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

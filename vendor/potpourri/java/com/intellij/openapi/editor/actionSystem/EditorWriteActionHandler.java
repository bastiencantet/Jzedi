package com.intellij.openapi.editor.actionSystem;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.*;

public abstract class EditorWriteActionHandler extends EditorActionHandler {
    protected EditorWriteActionHandler() {}
    protected EditorWriteActionHandler(boolean each) { super(each); }
    @Override public void doExecute(Editor editor, Caret caret, DataContext context) {
        if (!editor.getDocument().isWritable()) {
            throw new UnsupportedOperationException("This action requires a writable editor document");
        }
        executeWriteAction(editor, caret, context);
    }
    public void executeWriteAction(Editor editor, Caret caret, DataContext context) {
        executeWriteAction(editor, context);
    }
    public void executeWriteAction(Editor editor, DataContext context) {
        throw new UnsupportedOperationException("No write handler");
    }
}

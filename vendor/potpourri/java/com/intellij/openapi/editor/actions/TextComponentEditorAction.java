package com.intellij.openapi.editor.actions;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.*;

public abstract class TextComponentEditorAction extends EditorAction {
    protected TextComponentEditorAction(EditorActionHandler handler) { super(handler); }
    protected TextComponentEditorAction(EditorActionHandler handler, boolean allowSpeedSearch) { super(handler); }
    public static Editor getEditorFromContext(DataContext context) {
        var active = CommonDataKeys.EDITOR.getData(context);
        return active == null ? CommonDataKeys.EDITOR_EVEN_IF_INACTIVE.getData(context) : active;
    }
    @Override protected Editor getEditor(DataContext context) { return getEditorFromContext(context); }
    @Override public final ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
}

package com.intellij.openapi.editor.actionSystem;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.Editor;
import java.util.Objects;

public abstract class EditorAction extends AnAction {
    private EditorActionHandler handler;
    protected EditorAction(EditorActionHandler handler) { this.handler = handler; }
    public final EditorActionHandler getHandler() { return handler; }
    public final EditorActionHandler setupHandler(EditorActionHandler replacement) {
        var old = handler;
        handler = Objects.requireNonNull(replacement);
        return old;
    }
    protected Editor getEditor(DataContext context) { return CommonDataKeys.EDITOR.getData(context); }
    @Override public void update(AnActionEvent event) {
        var context = event.getDataContext();
        update(getEditor(context), event.getPresentation(), context);
    }
    public void update(Editor editor, Presentation presentation, DataContext context) {
        presentation.setEnabled(editor != null && handler != null && handler.isEnabled(editor, null, context));
    }
    @Override public final void actionPerformed(AnActionEvent event) {
        var context = event.getDataContext();
        actionPerformed(getEditor(context), context);
    }
    public final void actionPerformed(Editor editor, DataContext context) {
        if (editor != null) handler.execute(editor, null, context);
    }
}

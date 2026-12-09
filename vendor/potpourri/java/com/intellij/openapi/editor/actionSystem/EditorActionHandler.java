package com.intellij.openapi.editor.actionSystem;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.*;

public abstract class EditorActionHandler {
    private final boolean each;
    protected EditorActionHandler() { this(false); }
    protected EditorActionHandler(boolean each) { this.each = each; }
    public boolean runForAllCarets() { return each; }
    public boolean reverseCaretOrder() { return false; }
    public boolean isEnabled(Editor editor, DataContext context) { return true; }
    protected boolean isEnabledForCaret(Editor editor, Caret caret, DataContext context) {
        return isEnabled(editor, context);
    }
    public final boolean isEnabled(Editor editor, Caret caret, DataContext context) {
        if (caret != null) return isEnabledForCaret(editor, caret, context);
        if (!runForAllCarets()) return isEnabled(editor, context);
        return editor.getCaretModel().getAllCarets().stream().anyMatch(c ->
            isEnabledForCaret(editor, c, caretDataContext(context, c)));
    }
    public void execute(Editor editor, DataContext context) {
        throw new UnsupportedOperationException("No editor action handler");
    }
    protected void doExecute(Editor editor, Caret caret, DataContext context) { execute(editor, context); }
    public static DataContext caretDataContext(DataContext context, Caret caret) {
        return name -> CommonDataKeys.CARET.is(name) ? caret : context.getData(name);
    }
    public final void execute(Editor editor, Caret caret, DataContext context) {
        if (caret == null && runForAllCarets()) {
            editor.getCaretModel().runForEachCaret(c -> {
                var current = caretDataContext(context, c);
                if (isEnabledForCaret(editor, c, current)) doExecute(editor, c, current);
            }, reverseCaretOrder());
        } else doExecute(editor, caret, context);
    }
    public abstract static class ForEachCaret extends EditorActionHandler {
        protected ForEachCaret() { super(true); }
        @Override protected abstract void doExecute(Editor editor, Caret caret, DataContext context);
    }
}

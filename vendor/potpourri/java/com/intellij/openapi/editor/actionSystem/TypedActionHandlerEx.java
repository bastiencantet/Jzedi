package com.intellij.openapi.editor.actionSystem;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Editor;

public interface TypedActionHandlerEx extends TypedActionHandler {
    void beforeExecute(Editor editor, char c, DataContext context, ActionPlan plan);
}

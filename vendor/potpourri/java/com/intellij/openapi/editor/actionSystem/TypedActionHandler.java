package com.intellij.openapi.editor.actionSystem;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Editor;

@FunctionalInterface
public interface TypedActionHandler {
    void execute(Editor editor, char c, DataContext context);
}

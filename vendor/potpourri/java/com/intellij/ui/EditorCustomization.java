package com.intellij.ui;

import com.intellij.openapi.editor.ex.EditorEx;

@FunctionalInterface
public interface EditorCustomization {
    void customize(EditorEx editor);
}

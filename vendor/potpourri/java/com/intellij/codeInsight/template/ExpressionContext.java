package com.intellij.codeInsight.template;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiElement;

public interface ExpressionContext {
    Key<String> SELECTION = Key.create("live.template.selection");

    Project getProject();
    Editor getEditor();
    int getStartOffset();
    int getTemplateStartOffset();
    int getTemplateEndOffset();
    <T> T getProperty(Key<T> key);
    PsiElement getPsiElementAtStartOffset();
    TextResult getVariableValue(String name);
}

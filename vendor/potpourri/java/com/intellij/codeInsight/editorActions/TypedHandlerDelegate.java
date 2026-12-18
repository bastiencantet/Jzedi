package com.intellij.codeInsight.editorActions;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;

public abstract class TypedHandlerDelegate {
    public static final ExtensionPointName<TypedHandlerDelegate> EP_NAME =
            new ExtensionPointName<>("com.intellij.typedHandler", TypedHandlerDelegate.class);

    public enum Result { STOP, CONTINUE, DEFAULT }

    public Result checkAutoPopup(char c, Project project, Editor editor, PsiFile file) { return Result.CONTINUE; }
    public Result beforeSelectionRemoved(char c, Project project, Editor editor, PsiFile file) { return Result.CONTINUE; }
    public void newTypingStarted(char c, Editor editor, DataContext context) {}
    public Result beforeCharTyped(char c, Project project, Editor editor, PsiFile file, FileType type) { return Result.CONTINUE; }
    public Result charTyped(char c, Project project, Editor editor, PsiFile file) { return Result.CONTINUE; }
    public Result beforeClosingParenInserted(char c, Project project, Editor editor, PsiFile file) { return Result.CONTINUE; }
    public Result beforeClosingQuoteInserted(CharSequence quote, Project project, Editor editor, PsiFile file) { return Result.CONTINUE; }
    public boolean isImmediatePaintingEnabled(Editor editor, char c, DataContext context) { return true; }
}

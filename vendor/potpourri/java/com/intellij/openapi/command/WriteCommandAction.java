package com.intellij.openapi.command;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;

/** The native client commits the complete action as one undoable command. */
public abstract class WriteCommandAction<T> {
    public static void runWriteCommandAction(Project project, Runnable operation) {
        CommandProcessor.getInstance().executeCommand(project, operation, null, null);
    }
    public static void runWriteCommandAction(Project project, String name, String groupId, Runnable operation, PsiFile... files) {
        CommandProcessor.getInstance().executeCommand(project, operation, name, groupId);
    }
}

package com.intellij.openapi.command;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;

/** The native client commits the complete action as one undoable command. */
public abstract class WriteCommandAction<T> {
    public static Builder writeCommandAction(Project project) { return new CommandBuilder(project); }

    public interface Builder {
        Builder withName(String name);
        Builder shouldRecordActionForActiveDocument(boolean record);
        Builder withGlobalUndo();
        Builder withUndoConfirmationPolicy(UndoConfirmationPolicy policy);
    }

    static final class CommandBuilder implements Builder {
        final Project project;
        String name;
        UndoConfirmationPolicy confirmation = UndoConfirmationPolicy.DEFAULT;
        boolean recordForActiveDocument = true;
        boolean globalUndo;

        CommandBuilder(Project project) { this.project = project; }
        public Builder withName(String value) { name = value; return this; }
        public Builder shouldRecordActionForActiveDocument(boolean record) { recordForActiveDocument = record; return this; }
        public Builder withGlobalUndo() { globalUndo = true; return this; }
        public Builder withUndoConfirmationPolicy(UndoConfirmationPolicy policy) {
            confirmation = java.util.Objects.requireNonNull(policy);
            return this;
        }
    }

    public static void runWriteCommandAction(Project project, Runnable operation) {
        runWriteCommandAction(project, null, null, operation);
    }
    public static void runWriteCommandAction(Project project, String name, String groupId, Runnable operation, PsiFile... files) {
        var application = com.intellij.openapi.application.ApplicationManager.getApplication();
        CommandProcessor.getInstance().executeCommand(project, () -> application.runWriteAction(operation), name, groupId);
    }
}

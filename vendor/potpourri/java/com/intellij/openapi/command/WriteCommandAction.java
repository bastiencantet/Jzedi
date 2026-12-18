package com.intellij.openapi.command;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiElement;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.ThrowableComputable;
import com.intellij.util.ThrowableRunnable;
import java.util.Collection;
import java.util.List;

/** The native client commits the complete action as one undoable command. */
public abstract class WriteCommandAction<T> {
    public static Builder writeCommandAction(Project project) { return new CommandBuilder(project); }

    public static Builder writeCommandAction(PsiFile first, PsiFile... others) {
        var elements = new java.util.ArrayList<PsiElement>(List.of(others));
        elements.add(first);
        return writeCommandAction(first.getProject(), elements);
    }
    public static Builder writeCommandAction(Project project, PsiFile... files) {
        return writeCommandAction(project, List.of(files));
    }
    public static Builder writeCommandAction(Project project, Collection<? extends PsiElement> elements) {
        var builder = new CommandBuilder(project);
        builder.elements = List.copyOf(elements);
        return builder;
    }

    public interface Builder {
        Builder withGroupId(String value);
        <E extends Throwable> void run(ThrowableRunnable<E> action) throws E;
        <R, E extends Throwable> R compute(ThrowableComputable<R,E> action) throws E;
        Builder withName(String name);
        Builder shouldRecordActionForActiveDocument(boolean record);
        Builder withGlobalUndo();
        Builder withUndoConfirmationPolicy(UndoConfirmationPolicy policy);
    }

    static final class CommandBuilder implements Builder {
        final Project project;
        String name, group;
        List<? extends PsiElement> elements = List.of();
        public Builder withGroupId(String value) { group = value; return this; }
        void validate() {
            if (project != null && project.isDisposed()) throw new com.intellij.openapi.progress.ProcessCanceledException();
            for (var element : elements) {
                if (!element.isValid() || element.getProject() != project)
                    throw new com.intellij.util.IncorrectOperationException("Stale or foreign write target");
                var file = element.getContainingFile();
                var doc = file == null ? null : com.intellij.psi.PsiDocumentManager.getInstance(project).getDocument(file);
                if (doc == null ? !element.isWritable() : !doc.isWritable())
                    throw new com.intellij.util.IncorrectOperationException("Read-only write target");
            }
        }
        public <E extends Throwable> void run(ThrowableRunnable<E> action) throws E {
            compute(() -> { action.run(); return null; });
        }
        @SuppressWarnings("unchecked")
        public <R,E extends Throwable> R compute(ThrowableComputable<R,E> action) throws E {
            var result = new java.util.concurrent.atomic.AtomicReference<R>();
            var app = com.intellij.openapi.application.ApplicationManager.getApplication();
            try {
                CommandProcessor.getInstance().executeCommand(project, () -> app.runWriteAction(() -> {
                    validate();
                    try { result.set(action.compute()); }
                    catch (RuntimeException | Error failure) { throw failure; }
                    catch (Throwable failure) { throw new CheckedFailure(failure); }
                }), name, group, new CommandProcessor.Options(recordForActiveDocument, globalUndo, confirmation));
            } catch (CheckedFailure failure) { throw (E) failure.getCause(); }
            return result.get();
        }
        private static final class CheckedFailure extends RuntimeException {
            CheckedFailure(Throwable cause) { super(cause); }
        }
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
        writeCommandAction(project, files).withName(name).withGroupId(groupId).run(operation::run);
    }
    public static <R> R runWriteCommandAction(Project project, Computable<R> operation) {
        return writeCommandAction(project).compute(operation::compute);
    }
    public static <R,E extends Throwable> R runWriteCommandAction(Project project, ThrowableComputable<R,E> operation) throws E {
        return writeCommandAction(project).compute(operation);
    }
}

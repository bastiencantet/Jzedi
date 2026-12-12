package com.intellij.openapi.command;

import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.command.undo.UndoableAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Nested commands participate in the enclosing editor transaction. */
public abstract class CommandProcessor {
    private static final int MAX_UNDO_ACTIONS = 1024;
    private static final long MAX_UNDO_UNITS = 4L << 20;
    private static final CommandProcessor INSTANCE = new CommandProcessor() {};
    private final ThreadLocal<Command> current = new ThreadLocal<>();

    public record Options(boolean recordForActiveDocument, boolean globalUndo,
                          UndoConfirmationPolicy confirmation) {
        private static final Options DEFAULT = new Options(true, false, UndoConfirmationPolicy.DEFAULT);
    }

    private static final class Command {
        final Project project;
        final Runnable operation;
        String name;
        Object groupId;
        final Options options;
        final List<UndoableAction> undoActions = new ArrayList<>();
        long undoUnits;
        boolean undoOverflow;
        Command(Project project, Runnable operation, String name, Object groupId, Options options) {
            this.project = project;
            this.operation = operation;
            this.name = name;
            this.groupId = groupId;
            this.options = options;
        }
    }

    public static CommandProcessor getInstance() { return INSTANCE; }

    public void executeCommand(Project project, Runnable operation, String name, Object groupId) {
        executeCommand(project, operation, name, groupId, Options.DEFAULT);
    }

    public void executeCommand(Project project, Runnable operation, String name, Object groupId, Document document) {
        executeCommand(project, operation, name, groupId, Options.DEFAULT, document);
    }

    public void executeCommand(Project project, Runnable operation, String name, Object groupId,
                               UndoConfirmationPolicy confirmation) {
        executeCommand(project, operation, name, groupId, confirmation, true, null);
    }

    public void executeCommand(Project project, Runnable operation, String name, Object groupId,
                               UndoConfirmationPolicy confirmation, Document document) {
        executeCommand(project, operation, name, groupId, confirmation, true, document);
    }

    public void executeCommand(Project project, Runnable operation, String name, Object groupId,
                               UndoConfirmationPolicy confirmation, boolean recordForActiveDocument) {
        executeCommand(project, operation, name, groupId, confirmation, recordForActiveDocument, null);
    }

    public void executeCommand(Project project, Runnable operation, String name, Object groupId,
                               UndoConfirmationPolicy confirmation, boolean recordForActiveDocument, Document document) {
        executeCommand(project, operation, name, groupId,
                new Options(recordForActiveDocument, false, Objects.requireNonNull(confirmation)), document);
    }

    void executeCommand(Project project, Runnable operation, String name, Object groupId, Options options) {
        executeCommand(project, operation, name, groupId, options, null);
    }

    private void executeCommand(Project project, Runnable operation, String name, Object groupId,
                                Options options, Document document) {
        Objects.requireNonNull(operation);
        if (current.get() != null) {
            com.intellij.lang.LightTreeEdit.run(project, document, operation);
            return;
        }
        var command = new Command(project, operation, name, groupId, options);
        current.set(command);
        Throwable failure = null;
        try { com.intellij.lang.LightTreeEdit.run(project, document, operation); }
        catch (RuntimeException | Error error) {
            failure = error;
            throw error;
        } finally {
            current.remove();
            try {
                UndoManager.publishCommand(project, command.name, options, command.undoActions, command.undoOverflow);
            } catch (RuntimeException | Error historyFailure) {
                if (failure == null) throw historyFailure;
                if (failure != historyFailure) failure.addSuppressed(historyFailure);
            }
        }
    }

    public boolean appendUndoAction(Project project, UndoableAction action) {
        var command = current.get();
        if (command == null || command.project != project) return false;
        if (command.undoOverflow) return true;
        command.undoUnits += UndoManager.retainedUnits(action);
        if (command.undoActions.size() == MAX_UNDO_ACTIONS || command.undoUnits > MAX_UNDO_UNITS) {
            command.undoActions.clear();
            command.undoOverflow = true;
        } else {
            command.undoActions.add(action);
        }
        return true;
    }

    public Options getCurrentCommandOptions() { return current.get() == null ? null : current.get().options; }

    public boolean isCommandInProgress() { return current.get() != null; }
    public Runnable getCurrentCommand() { return current.get() == null ? null : current.get().operation; }
    public String getCurrentCommandName() { return current.get() == null ? null : current.get().name; }
    public Project getCurrentCommandProject() { return current.get() == null ? null : current.get().project; }
    public Object getCurrentCommandGroupId() { return current.get() == null ? null : current.get().groupId; }
    public void setCurrentCommandName(String name) { if (current.get() != null) current.get().name = name; }
    public void setCurrentCommandGroupId(Object id) { if (current.get() != null) current.get().groupId = id; }
}

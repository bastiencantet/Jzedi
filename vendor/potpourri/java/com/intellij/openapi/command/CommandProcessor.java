package com.intellij.openapi.command;

import com.intellij.openapi.project.Project;
import java.util.Objects;

/** Nested commands participate in the enclosing editor transaction. */
public abstract class CommandProcessor {
    private static final CommandProcessor INSTANCE = new CommandProcessor() {};
    private final ThreadLocal<Command> current = new ThreadLocal<>();

    private static final class Command {
        final Project project;
        final Runnable operation;
        String name;
        Object groupId;
        Command(Project project, Runnable operation, String name, Object groupId) {
            this.project = project;
            this.operation = operation;
            this.name = name;
            this.groupId = groupId;
        }
    }

    public static CommandProcessor getInstance() { return INSTANCE; }

    public void executeCommand(Project project, Runnable operation, String name, Object groupId) {
        Objects.requireNonNull(operation);
        if (current.get() != null) {
            operation.run();
            return;
        }
        current.set(new Command(project, operation, name, groupId));
        try { operation.run(); }
        finally { current.remove(); }
    }

    public boolean isCommandInProgress() { return current.get() != null; }
    public Runnable getCurrentCommand() { return current.get() == null ? null : current.get().operation; }
    public String getCurrentCommandName() { return current.get() == null ? null : current.get().name; }
    public Project getCurrentCommandProject() { return current.get() == null ? null : current.get().project; }
    public Object getCurrentCommandGroupId() { return current.get() == null ? null : current.get().groupId; }
    public void setCurrentCommandName(String name) { if (current.get() != null) current.get().name = name; }
    public void setCurrentCommandGroupId(Object id) { if (current.get() != null) current.get().groupId = id; }
}

package com.intellij.execution.configurations;

import com.intellij.execution.DefaultExecutionResult;
import com.intellij.execution.ExecutionException;
import com.intellij.execution.ExecutionResult;
import com.intellij.execution.ExecutionTarget;
import com.intellij.execution.Executor;
import com.intellij.execution.filters.Filter;
import com.intellij.execution.filters.TextConsoleBuilder;
import com.intellij.execution.filters.TextConsoleBuilderFactory;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.ProgramRunner;
import com.intellij.execution.ui.ConsoleView;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.application.ApplicationManager;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public abstract class CommandLineState implements RunProfileState {
    private final ExecutionEnvironment environment;
    private TextConsoleBuilder consoleBuilder;

    protected CommandLineState(ExecutionEnvironment environment) {
        this.environment = Objects.requireNonNull(environment);
        consoleBuilder = TextConsoleBuilderFactory.getInstance().createBuilder(environment.getProject());
    }
    public ExecutionEnvironment getEnvironment() { return environment; }
    public RunnerSettings getRunnerSettings() { return environment.getRunnerSettings(); }
    public ExecutionTarget getExecutionTarget() { return environment.getExecutionTarget(); }
    public TextConsoleBuilder getConsoleBuilder() { return consoleBuilder; }
    public void setConsoleBuilder(TextConsoleBuilder value) { consoleBuilder = value; }
    public void addConsoleFilters(Filter... filters) {
        if (consoleBuilder != null) consoleBuilder.filters(filters);
    }

    @Override public ExecutionResult execute(Executor executor, ProgramRunner<?> runner) throws ExecutionException {
        var handler = Objects.requireNonNull(startProcess(), "The run state did not start a process");
        ConsoleView console = null;
        try {
            console = createConsole(executor);
            if (console != null) console.attachToProcess(handler);
            return new DefaultExecutionResult(console, handler, createActions(console, handler, executor));
        } catch (ExecutionException | RuntimeException | Error failure) {
            try { handler.destroyProcess(); }
            finally { if (console != null) console.dispose(); }
            throw failure;
        }
    }

    protected ConsoleView createConsole(Executor executor) throws ExecutionException {
        if (consoleBuilder == null || environment.isHeadless()) return null;
        var result = new AtomicReference<ConsoleView>();
        ApplicationManager.getApplication().invokeAndWait(() -> result.set(consoleBuilder.getConsole()));
        return result.get();
    }

    protected abstract ProcessHandler startProcess() throws ExecutionException;
    protected AnAction[] createActions(ConsoleView console, ProcessHandler handler) { return AnAction.EMPTY_ARRAY; }
    protected AnAction[] createActions(ConsoleView console, ProcessHandler handler, Executor executor) {
        return createActions(console, handler);
    }
}

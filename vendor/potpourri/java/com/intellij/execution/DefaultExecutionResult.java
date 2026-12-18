package com.intellij.execution;

import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.ui.ExecutionConsole;
import com.intellij.openapi.actionSystem.AnAction;

public class DefaultExecutionResult implements ExecutionResult {
    private final ExecutionConsole console;
    private final ProcessHandler handler;
    private AnAction[] actions;
    private AnAction[] restartActions = AnAction.EMPTY_ARRAY;

    public DefaultExecutionResult() { this(null, null); }
    public DefaultExecutionResult(ProcessHandler handler) { this(null, handler); }
    public DefaultExecutionResult(ExecutionConsole console, ProcessHandler handler, AnAction... actions) {
        this.console = console;
        this.handler = handler;
        setActions(actions);
    }
    public DefaultExecutionResult(ExecutionConsole console, ProcessHandler handler) { this(console, handler, AnAction.EMPTY_ARRAY); }
    @Override public ExecutionConsole getExecutionConsole() { return console; }
    @Override public AnAction[] getActions() { return actions.clone(); }
    @Override public ProcessHandler getProcessHandler() { return handler; }
    public void setActions(AnAction... values) { actions = values.clone(); }
    public AnAction[] getRestartActions() { return restartActions.clone(); }
    public void setRestartActions(AnAction... values) { restartActions = values.clone(); }
    public AnAction[] getAdditionalStopActions() { return AnAction.EMPTY_ARRAY; }
}

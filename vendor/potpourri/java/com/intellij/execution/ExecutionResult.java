package com.intellij.execution;

import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.ui.ExecutionConsole;
import com.intellij.openapi.actionSystem.AnAction;

public interface ExecutionResult {
    ExecutionConsole getExecutionConsole();
    AnAction[] getActions();
    ProcessHandler getProcessHandler();
}

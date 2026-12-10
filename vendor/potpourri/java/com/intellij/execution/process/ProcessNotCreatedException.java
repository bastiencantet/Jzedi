package com.intellij.execution.process;

import com.intellij.execution.ExecutionException;

public class ProcessNotCreatedException extends ExecutionException {
    public ProcessNotCreatedException(String message, com.intellij.execution.configurations.GeneralCommandLine line) { super(message); }
    public ProcessNotCreatedException(String message, Throwable cause) { super(message, cause); }
}

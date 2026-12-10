package com.intellij.execution.process;

import com.intellij.execution.ExecutionException;

public class ProcessNotCreatedException extends ExecutionException {
    public ProcessNotCreatedException(String message, Throwable cause) { super(message, cause); }
}

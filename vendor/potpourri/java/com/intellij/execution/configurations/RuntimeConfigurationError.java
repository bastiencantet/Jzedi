package com.intellij.execution.configurations;

public class RuntimeConfigurationError extends RuntimeConfigurationException {
    public RuntimeConfigurationError(String message) { super(message); }
    public RuntimeConfigurationError(String message, String title) { super(message, title); }
}

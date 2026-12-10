package com.intellij.execution.configurations;

import com.intellij.openapi.options.ConfigurationException;

public class RuntimeConfigurationException extends ConfigurationException {
    public RuntimeConfigurationException(String message) { super(message); }
    public RuntimeConfigurationException(String message, String title) { super(message, title); }
}

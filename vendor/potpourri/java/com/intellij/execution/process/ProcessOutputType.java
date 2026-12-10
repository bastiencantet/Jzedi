package com.intellij.execution.process;

import com.intellij.openapi.util.Key;

public final class ProcessOutputType extends Key<Object> {
    public static final ProcessOutputType STDOUT = new ProcessOutputType("stdout");
    public static final ProcessOutputType STDERR = new ProcessOutputType("stderr");
    public static final ProcessOutputType SYSTEM = new ProcessOutputType("system");
    private ProcessOutputType(String name) { super(name); }
}

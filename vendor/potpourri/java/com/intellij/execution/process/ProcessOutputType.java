package com.intellij.execution.process;

import com.intellij.openapi.util.Key;

public final class ProcessOutputType extends Key<Object> {
    public static final ProcessOutputType STDOUT = new ProcessOutputType("stdout");
    public static final ProcessOutputType STDERR = new ProcessOutputType("stderr");
    public static final ProcessOutputType SYSTEM = new ProcessOutputType("system");

    private final ProcessOutputType base;

    private ProcessOutputType(String name) {
        super(name);
        base = this;
    }

    public ProcessOutputType(String name, ProcessOutputType base) {
        super(name);
        this.base = java.util.Objects.requireNonNull(base).getBaseOutputType();
    }

    public ProcessOutputType getBaseOutputType() { return base; }
    public boolean isStderr() { return base == STDERR; }
    public boolean isStdout() { return base == STDOUT; }
    public static boolean isStderr(Key<?> type) {
        return type instanceof ProcessOutputType output && output.isStderr();
    }
    public static boolean isStdout(Key<?> type) {
        return type instanceof ProcessOutputType output && output.isStdout();
    }
}

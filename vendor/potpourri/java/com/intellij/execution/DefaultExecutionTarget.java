package com.intellij.execution;

import javax.swing.Icon;

public final class DefaultExecutionTarget extends ExecutionTarget {
    public static final ExecutionTarget INSTANCE = new DefaultExecutionTarget();
    private DefaultExecutionTarget() {}
    @Override public String getId() { return "default"; }
    @Override public String getDisplayName() { return "Local Machine"; }
    @Override public Icon getIcon() { return null; }
}

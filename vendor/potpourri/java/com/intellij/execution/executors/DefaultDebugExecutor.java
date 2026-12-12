package com.intellij.execution.executors;

import com.intellij.execution.Executor;
import javax.swing.Icon;

public class DefaultDebugExecutor extends Executor {
    public static final String EXECUTOR_ID = "Debug";
    private static final Executor INSTANCE = new DefaultDebugExecutor();

    public static Executor getDebugExecutorInstance() { return INSTANCE; }
    @Override public String getId() { return EXECUTOR_ID; }
    @Override public String getToolWindowId() { return EXECUTOR_ID; }
    @Override public String getActionName() { return EXECUTOR_ID; }
    @Override public String getStartActionText() { return EXECUTOR_ID; }
    @Override public String getDescription() { return EXECUTOR_ID; }
    @Override public String getContextActionId() { return "DebugClass"; }
    @Override public String getHelpId() { return null; }
    @Override public Icon getIcon() { return null; }
}

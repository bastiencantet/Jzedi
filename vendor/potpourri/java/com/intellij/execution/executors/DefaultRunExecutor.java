package com.intellij.execution.executors;

import com.intellij.execution.Executor;
import javax.swing.Icon;

public class DefaultRunExecutor extends Executor {
    public static final String EXECUTOR_ID = "Run";
    private static final Executor INSTANCE = new DefaultRunExecutor();

    public static Executor getRunExecutorInstance() { return INSTANCE; }
    @Override public String getId() { return EXECUTOR_ID; }
    @Override public String getToolWindowId() { return EXECUTOR_ID; }
    @Override public String getActionName() { return EXECUTOR_ID; }
    @Override public String getStartActionText() { return EXECUTOR_ID; }
    @Override public String getDescription() { return EXECUTOR_ID; }
    @Override public String getContextActionId() { return "RunClass"; }
    @Override public String getHelpId() { return null; }
    @Override public Icon getIcon() { return null; }
}

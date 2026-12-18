package com.intellij.execution;

import com.intellij.execution.configurations.RunConfiguration;
import javax.swing.Icon;

public abstract class ExecutionTarget {
    public abstract String getId();
    public abstract String getDisplayName();
    public abstract Icon getIcon();
    public String getGroupName() { return ""; }
    public String getDescription() { return getDisplayName(); }
    public boolean canRun(RunConfiguration configuration) { return isReady() && !configuration.getProject().isDisposed(); }
    public boolean isReady() { return true; }
    public boolean isExternallyManaged() { return false; }
    @Override public boolean equals(Object other) {
        return other instanceof ExecutionTarget target && target.getClass() == getClass() && getId().equals(target.getId());
    }
    @Override public int hashCode() { return getId().hashCode(); }
    @Override public String toString() { return getDisplayName(); }
}

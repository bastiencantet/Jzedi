package com.intellij.execution.ui;

import com.intellij.execution.Executor;

public interface RunContentWithExecutorListener {
    default void contentSelected(RunContentDescriptor descriptor, Executor executor) {}
    default void contentRemoved(RunContentDescriptor descriptor, Executor executor) {}
}

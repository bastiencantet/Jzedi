package com.intellij.execution.process;

import com.intellij.openapi.util.Key;

public interface ProcessListener {
    default void startNotified(ProcessEvent event) {}
    default void onTextAvailable(ProcessEvent event, Key<?> type) {}
    default void processWillTerminate(ProcessEvent event, boolean willBeDestroyed) {}
    default void processTerminated(ProcessEvent event) {}
}

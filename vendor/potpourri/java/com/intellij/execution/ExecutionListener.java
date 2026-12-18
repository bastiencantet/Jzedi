package com.intellij.execution;

import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import java.util.EventListener;

public interface ExecutionListener extends EventListener {
    default void processStartScheduled(String executor, ExecutionEnvironment environment) {}
    default void processStarting(String executor, ExecutionEnvironment environment) {}
    default void processNotStarted(String executor, ExecutionEnvironment environment) {}
    default void processNotStarted(String executor, ExecutionEnvironment environment, Throwable cause) {
        processNotStarted(executor, environment);
    }
    default void processStarting(String executor, ExecutionEnvironment environment, ProcessHandler handler) {}
    default void processStarted(String executor, ExecutionEnvironment environment, ProcessHandler handler) {}
    default void processTerminating(String executor, ExecutionEnvironment environment, ProcessHandler handler) {
        processTerminating(environment.getRunProfile(), handler);
    }
    default void processTerminated(String executor, ExecutionEnvironment environment, ProcessHandler handler, int exitCode) {
        processTerminated(environment.getRunProfile(), handler);
    }
    default void processTerminating(RunProfile profile, ProcessHandler handler) {}
    default void processTerminated(RunProfile profile, ProcessHandler handler) {}
}

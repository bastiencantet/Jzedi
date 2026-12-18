package com.intellij.execution;

import com.intellij.execution.executors.DefaultDebugExecutor;
import com.intellij.execution.executors.DefaultRunExecutor;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import java.util.LinkedHashMap;

public abstract class ExecutorRegistry {
    private static final ExtensionPointName<Executor> EP = new ExtensionPointName<>("com.intellij.executor");

    public static ExecutorRegistry getInstance() {
        return ApplicationManager.getApplication().getService(LocalRegistry.class);
    }
    public final Executor[] getRegisteredExecutors() {
        var executors = new LinkedHashMap<String, Executor>();
        executors.put(DefaultRunExecutor.EXECUTOR_ID, DefaultRunExecutor.getRunExecutorInstance());
        var debug = DefaultDebugExecutor.getDebugExecutorInstance();
        executors.put(debug.getId(), debug);
        for (var executor : EP.getExtensionList()) executors.put(executor.getId(), executor);
        return executors.values().toArray(Executor[]::new);
    }
    public abstract Executor getExecutorById(String id);
    public final boolean isStarting(Project project, String executor, String runner) {
        return ExecutionManager.getInstance(project).isStarting(executor, runner, null);
    }
    public final boolean isStarting(ExecutionEnvironment environment) {
        return ExecutionManager.getInstance(environment.getProject()).isStarting(environment);
    }

    private static final class LocalRegistry extends ExecutorRegistry {
        @Override public Executor getExecutorById(String id) {
            for (var executor : getRegisteredExecutors()) if (executor.getId().equals(id)) return executor;
            return null;
        }
    }
}

package com.intellij.execution;

import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.ui.RunContentDescriptor;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;

public abstract class RunProfileStarter {
    public RunContentDescriptor execute(RunProfileState state, ExecutionEnvironment environment) throws ExecutionException {
        throw new ExecutionException("The run profile starter does not implement synchronous execution");
    }
    public Promise<RunContentDescriptor> executeAsync(ExecutionEnvironment environment) throws ExecutionException {
        return Promises.resolvedPromise(execute(environment.getState(), environment));
    }
}

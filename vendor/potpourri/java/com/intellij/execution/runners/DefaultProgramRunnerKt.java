package com.intellij.execution.runners;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.ExecutionResult;
import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.ui.RunContentDescriptor;

public final class DefaultProgramRunnerKt {
    private DefaultProgramRunnerKt() {}

    public static RunContentDescriptor executeState(RunProfileState state, ExecutionEnvironment environment, ProgramRunner<?> runner)
            throws ExecutionException {
        var result = state.execute(environment.getExecutor(), runner);
        if (result != null) runner.onProcessStarted(environment.getRunnerSettings(), result);
        return showRunContent(result, environment);
    }
    public static RunContentDescriptor showRunContent(ExecutionResult result, ExecutionEnvironment environment) {
        return com.intellij.execution.ui.ExecutionUiService.getInstance().showRunContent(result, environment);
    }
}

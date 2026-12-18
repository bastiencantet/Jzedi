package com.intellij.execution.runners;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.ExecutionManager;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunnerSettings;
import com.intellij.execution.executors.DefaultRunExecutor;

public class StateProgramRunner implements ProgramRunner<RunnerSettings> {
    public static final StateProgramRunner INSTANCE = new StateProgramRunner();

    @Override public String getRunnerId() { return DefaultRunExecutor.EXECUTOR_ID; }
    @Override public boolean canRun(String executorId, RunProfile profile) { return getRunnerId().equals(executorId); }

    @Override public void execute(ExecutionEnvironment environment) throws ExecutionException {
        var manager = ExecutionManager.getInstance(environment.getProject());
        manager.startRunProfile(environment, state -> {
            if (state == null) throw new ExecutionException("The run configuration has no state");
            return DefaultProgramRunnerKt.executeState(state, environment, this);
        });
    }
}

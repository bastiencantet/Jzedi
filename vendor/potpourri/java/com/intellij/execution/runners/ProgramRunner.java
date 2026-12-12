package com.intellij.execution.runners;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunnerSettings;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.remoteServer.impl.runtime.DeployToServerRunner;

public interface ProgramRunner<T extends RunnerSettings> {
    ExtensionPointName<ProgramRunner<?>> PROGRAM_RUNNER_EP = new ExtensionPointName<>("com.intellij.programRunner");

    static ProgramRunner<?> findRunnerById(String id) {
        var declared = PROGRAM_RUNNER_EP.findFirstSafe(candidate -> id.equals(candidate.getRunnerId()));
        return declared == null && DeployToServerRunner.RUNNER_ID.equals(id)
            ? DeployToServerRunner.INSTANCE : declared;
    }

    String getRunnerId();
    boolean canRun(String executorId, RunProfile profile);
    void execute(ExecutionEnvironment environment) throws ExecutionException;
}

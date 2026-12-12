package com.intellij.remoteServer.impl.runtime;

import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.executors.DefaultRunExecutor;
import com.intellij.execution.runners.StateProgramRunner;
import com.intellij.remoteServer.impl.configuration.deployment.DeployToServerRunConfiguration;

public class DeployToServerRunner extends StateProgramRunner {
    public static final String RUNNER_ID = "DeployToServer";
    public static final DeployToServerRunner INSTANCE = new DeployToServerRunner();

    @Override public String getRunnerId() { return RUNNER_ID; }
    @Override public boolean canRun(String executorId, RunProfile profile) {
        return DefaultRunExecutor.EXECUTOR_ID.equals(executorId) && profile instanceof DeployToServerRunConfiguration<?, ?>;
    }
}

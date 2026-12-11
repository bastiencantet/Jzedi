package com.intellij.execution.process;

import com.intellij.execution.configurations.GeneralCommandLine;
import java.nio.charset.Charset;

public class KillableProcessHandler extends OSProcessHandler {
    public KillableProcessHandler(GeneralCommandLine line) throws ProcessNotCreatedException {
        super(line);
    }

    public KillableProcessHandler(Process process, String commandLine, Charset charset) {
        super(process, commandLine, charset);
    }

    public boolean canKillProcess() { return !isProcessTerminated() && getProcess().isAlive(); }

    public void killProcess() { requestDestruction(() -> getProcess().destroyForcibly()); }
}

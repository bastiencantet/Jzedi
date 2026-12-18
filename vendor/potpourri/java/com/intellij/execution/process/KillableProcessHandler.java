package com.intellij.execution.process;

import com.intellij.execution.configurations.GeneralCommandLine;
import java.nio.charset.Charset;

public class KillableProcessHandler extends OSProcessHandler implements com.intellij.execution.KillableProcess {
    private boolean killSoftly = true;
    public KillableProcessHandler(GeneralCommandLine line) throws ProcessNotCreatedException {
        super(line);
    }

    public KillableProcessHandler(Process process, String commandLine, Charset charset) {
        super(process, commandLine, charset);
    }

    public void setShouldKillProcessSoftly(boolean value) { killSoftly = value; }
    @Override protected void doDestroyProcess() {
        if (killSoftly) super.doDestroyProcess();
        else getProcess().destroyForcibly();
    }

    public boolean canKillProcess() { return !isProcessTerminated() && getProcess().isAlive(); }

    public void killProcess() { requestDestruction(() -> getProcess().destroyForcibly()); }
}

package com.intellij.execution.process;

import com.intellij.execution.KillableProcess;
import com.intellij.execution.configurations.GeneralCommandLine;
import java.io.File;
import java.nio.charset.Charset;
import java.util.Set;

public class KillableColoredProcessHandler extends ColoredProcessHandler implements KillableProcess {
    private boolean recursive = true;

    public KillableColoredProcessHandler(GeneralCommandLine line) throws ProcessNotCreatedException { super(line); }
    public KillableColoredProcessHandler(GeneralCommandLine line, boolean recursive) throws ProcessNotCreatedException {
        super(line);
        this.recursive = recursive;
    }
    protected KillableColoredProcessHandler(Process process, GeneralCommandLine line) {
        this(process, line.getPreparedCommandLine(), line.getCharset());
    }
    public KillableColoredProcessHandler(Process process, String line) { this(process, line, null); }
    public KillableColoredProcessHandler(Process process, String line, Charset charset) { super(process, line, charset); }
    @Override public boolean canKillProcess() { return !isProcessTerminated() && getProcess().isAlive(); }
    @Override protected boolean shouldDestroyProcessRecursively() { return recursive; }
    @Override public void killProcess() {
        requestDestruction(() -> {
            if (recursive) {
                try { getProcess().descendants().forEach(ProcessHandle::destroyForcibly); }
                catch (UnsupportedOperationException ignored) { /* Custom process without native children. */ }
            }
            getProcess().destroyForcibly();
        });
    }

    public static class Silent extends KillableColoredProcessHandler {
        public Silent(GeneralCommandLine line) throws ProcessNotCreatedException { super(line); }
        public Silent(Process process, String line, Charset charset, Set<File> files) { super(process, line, charset); }
    }
}

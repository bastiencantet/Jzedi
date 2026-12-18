package com.intellij.execution.process;

import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.progress.ProgressIndicator;
import java.nio.charset.Charset;

public class CapturingProcessHandler extends OSProcessHandler {
    private CapturingProcessRunner capture;

    public CapturingProcessHandler(GeneralCommandLine line) throws ProcessNotCreatedException { super(line); }
    public CapturingProcessHandler(Process process, Charset charset, String commandLine) { super(process, commandLine, charset); }

    private synchronized CapturingProcessRunner capture() {
        if (capture == null) capture = new CapturingProcessRunner(this, this::createProcessAdapter);
        return capture;
    }

    protected CapturingProcessAdapter createProcessAdapter(ProcessOutput output) { return new CapturingProcessAdapter(output); }
    public final ProcessOutput runProcess() { return capture().runProcess(); }
    public ProcessOutput runProcess(int timeout) { return capture().runProcess(timeout); }
    public ProcessOutput runProcess(int timeout, boolean destroyOnTimeout) { return capture().runProcess(timeout, destroyOnTimeout); }
    public ProcessOutput runProcessWithProgressIndicator(ProgressIndicator indicator) { return capture().runProcess(indicator); }
    public ProcessOutput runProcessWithProgressIndicator(ProgressIndicator indicator, int timeout) {
        return capture().runProcess(indicator, timeout);
    }
    public ProcessOutput runProcessWithProgressIndicator(ProgressIndicator indicator, int timeout, boolean destroyOnTimeout) {
        return capture().runProcess(indicator, timeout, destroyOnTimeout);
    }
}

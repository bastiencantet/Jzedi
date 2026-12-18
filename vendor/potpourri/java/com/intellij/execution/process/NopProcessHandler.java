package com.intellij.execution.process;

import java.io.OutputStream;

public class NopProcessHandler extends ProcessHandler {
    @Override protected void destroyProcessImpl() { notifyProcessTerminated(0); }
    @Override protected void detachProcessImpl() { notifyProcessDetached(); }
    @Override public boolean detachIsDefault() { return false; }
    @Override public OutputStream getProcessInput() { return null; }
}

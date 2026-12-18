package com.intellij.execution.process;

import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.Objects;

public abstract class BaseProcessHandler<T extends Process> extends ProcessHandler {
    protected final T myProcess;
    protected final String myCommandLine;
    protected final Charset myCharset;

    public BaseProcessHandler(T process, String commandLine, Charset charset) {
        myProcess = Objects.requireNonNull(process);
        myCommandLine = commandLine;
        myCharset = charset == null ? Charset.defaultCharset() : charset;
    }

    @Override public java.util.concurrent.CompletableFuture<Long> getNativePid() {
        try { return java.util.concurrent.CompletableFuture.completedFuture(myProcess.pid()); }
        catch (UnsupportedOperationException unavailable) { return super.getNativePid(); }
    }
    public T getProcess() { return myProcess; }
    public String getCommandLine() { return myCommandLine; }
    public String getCommandLineForLog() { return getCommandLine(); }
    public Charset getCharset() { return myCharset; }
    @Override public OutputStream getProcessInput() { return getProcess().getOutputStream(); }
}

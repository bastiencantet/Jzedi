package com.intellij.execution.process;

import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.util.Key;
import java.io.*;
import java.nio.charset.Charset;
import java.util.concurrent.CompletableFuture;

public class OSProcessHandler extends ProcessHandler {
    private final Process process;
    private final String command;
    private final Charset charset;
    private final ClassLoader loader = Thread.currentThread().getContextClassLoader();
    private boolean pty;

    public OSProcessHandler(GeneralCommandLine line) throws ProcessNotCreatedException {
        command = line.getPreparedCommandLine();
        charset = line.getCharset();
        process = line.createProcess();
    }
    public String getCommandLine() { return command; }
    public Process getProcess() { return process; }
    public OutputStream getProcessInput() { return process.getOutputStream(); }
    public void setHasPty(boolean value) { pty = value; }
    public boolean hasPty() { return pty; }

    private void inWindow(Runnable task) {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try { thread.setContextClassLoader(loader); task.run(); }
        finally { thread.setContextClassLoader(previous); }
    }

    private CompletableFuture<Void> read(InputStream input, Key<?> type) {
        return CompletableFuture.runAsync(() -> inWindow(() -> {
            try (var reader = new InputStreamReader(input, charset)) {
                char[] buffer = new char[4096];
                for (int count; (count = reader.read(buffer)) != -1;) {
                    notifyTextAvailable(new String(buffer, 0, count), type);
                }
            } catch (IOException error) {
                if (!isProcessTerminating() && !isProcessTerminated())
                    System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Process stream closed", error);
            }
        }), ProcessIOExecutorService.INSTANCE);
    }

    public void startNotify() {
        if (!begin()) return;
        try {
            var out = read(process.getInputStream(), ProcessOutputTypes.STDOUT);
            var err = read(process.getErrorStream(), ProcessOutputTypes.STDERR);
            CompletableFuture.allOf(out, err, process.onExit()).whenComplete((ignored, failure) ->
                inWindow(() -> finish(process.exitValue())));
        } catch (RuntimeException error) {
            process.destroyForcibly();
            finish(-1);
            throw error;
        }
    }
    public void destroyProcess() {
        if (isProcessTerminated()) return;
        terminating(true);
        doDestroyProcess();
        if (!isStartNotified()) process.onExit().thenAccept(done -> inWindow(() -> finish(done.exitValue())));
    }
    protected void doDestroyProcess() { process.destroy(); }
    protected boolean shouldDestroyProcessRecursively() { return false; }
    public void detachProcess() { finish(0); }
}

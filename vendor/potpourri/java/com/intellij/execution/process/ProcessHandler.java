package com.intellij.execution.process;

import com.intellij.openapi.util.Key;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public abstract class ProcessHandler extends com.intellij.openapi.util.UserDataHolderBase {
    private final CopyOnWriteArrayList<ProcessListener> listeners = new CopyOnWriteArrayList<>();
    private final CountDownLatch finished = new CountDownLatch(1);
    private volatile Integer exitCode;
    private volatile boolean started;
    private volatile boolean terminating;

    public void addProcessListener(ProcessListener listener) { listeners.addIfAbsent(listener); }
    public void removeProcessListener(ProcessListener listener) { listeners.remove(listener); }
    public boolean isStartNotified() { return started; }
    public boolean isProcessTerminating() { return terminating && exitCode == null; }
    public boolean isProcessTerminated() { return exitCode != null; }
    public Integer getExitCode() { return exitCode; }
    public abstract void startNotify();
    public abstract void destroyProcess();
    public abstract void detachProcess();
    public abstract java.io.OutputStream getProcessInput();

    public boolean waitFor() {
        try {
            finished.await();
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public boolean waitFor(long timeoutMillis) {
        try {
            return finished.await(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void fire(Consumer<ProcessListener> event) {
        for (var listener : listeners) {
            try { event.accept(listener); }
            catch (RuntimeException | LinkageError failure) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Process listener failed", failure);
            }
        }
    }
    protected synchronized boolean begin() {
        if (started || isProcessTerminated()) return false;
        started = true;
        fire(listener -> listener.startNotified(new ProcessEvent(this)));
        return true;
    }
    protected synchronized void terminating(boolean destroy) {
        if (terminating || isProcessTerminated()) return;
        terminating = true;
        fire(listener -> listener.processWillTerminate(new ProcessEvent(this), destroy));
    }
    protected synchronized void finish(int code) {
        if (isProcessTerminated()) return;
        terminating(false);
        if (isProcessTerminated()) return;
        exitCode = code;
        try {
            fire(listener -> listener.processTerminated(new ProcessEvent(this, code)));
        } finally {
            listeners.clear();
            finished.countDown();
        }
    }
    public synchronized void notifyTextAvailable(String text, Key<?> key) {
        if (!isProcessTerminated()) fire(listener -> listener.onTextAvailable(new ProcessEvent(this, text), key));
    }
}

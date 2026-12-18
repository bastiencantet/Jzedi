package com.intellij.execution.process;

import com.intellij.openapi.util.Key;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public abstract class ProcessHandler extends com.intellij.openapi.util.UserDataHolderBase {
    public static final Key<Boolean> SILENTLY_DESTROY_ON_CLOSE = Key.create("SILENTLY_DESTROY_ON_CLOSE");
    public static final Key<Boolean> TERMINATION_REQUESTED = Key.create("TERMINATION_REQUESTED");

    private final CopyOnWriteArrayList<ProcessListener> listeners = new CopyOnWriteArrayList<>();
    private final CountDownLatch finished = new CountDownLatch(1);
    private volatile Integer exitCode;
    private volatile boolean started;
    private volatile boolean terminating;
    private boolean notifyingTermination;

    public void addProcessListener(ProcessListener listener) {
        if (isProcessTerminated()) return;
        listeners.addIfAbsent(java.util.Objects.requireNonNull(listener));
        if (isProcessTerminated()) listeners.remove(listener);
    }
    public void addProcessListener(ProcessListener listener, com.intellij.openapi.Disposable parent) {
        addProcessListener(listener);
        if (!isProcessTerminated() && !com.intellij.openapi.util.Disposer.tryRegister(parent, () -> removeProcessListener(listener)))
            removeProcessListener(listener);
    }
    public java.util.concurrent.CompletableFuture<Long> getNativePid() {
        return java.util.concurrent.CompletableFuture.completedFuture(null);
    }
    public boolean isSilentlyDestroyOnClose() { return Boolean.TRUE.equals(getUserData(SILENTLY_DESTROY_ON_CLOSE)); }
    public boolean detachIsDefault() { return false; }
    public void removeProcessListener(ProcessListener listener) { listeners.remove(listener); }
    public boolean isStartNotified() { return started; }
    public boolean isProcessTerminating() { return terminating && exitCode == null; }
    public boolean isProcessTerminated() { return exitCode != null; }
    public Integer getExitCode() { return exitCode; }
    public void startNotify() { begin(); }
    public void destroyProcess() {
        if (isProcessTerminated()) return;
        terminating(true);
        destroyProcessImpl();
    }
    public void detachProcess() {
        if (isProcessTerminated()) return;
        terminating(false);
        detachProcessImpl();
    }
    protected void destroyProcessImpl() { notifyProcessTerminated(0); }
    protected void detachProcessImpl() { notifyProcessDetached(); }
    protected void notifyProcessTerminated(int code) { finish(code); }
    protected void notifyProcessDetached() { finish(0); }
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
        if (destroy) putUserData(TERMINATION_REQUESTED, true);
        fire(listener -> listener.processWillTerminate(new ProcessEvent(this), destroy));
    }
    protected synchronized void finish(int code) {
        if (isProcessTerminated()) return;
        terminating(false);
        if (isProcessTerminated()) return;
        exitCode = code;
        notifyingTermination = true;
        try {
            fire(listener -> listener.processTerminated(new ProcessEvent(this, code)));
        } finally {
            notifyingTermination = false;
            listeners.clear();
            finished.countDown();
        }
    }
    public synchronized void notifyTextAvailable(String text, Key<?> key) {
        if (!isProcessTerminated() || notifyingTermination && key == ProcessOutputTypes.SYSTEM)
            fire(listener -> listener.onTextAvailable(new ProcessEvent(this, text), key));
    }
}

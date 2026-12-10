package com.intellij.openapi.vcs;

public abstract class StartedActivated {
    private boolean started;
    private boolean active;

    protected abstract void start() throws VcsException;
    protected abstract void shutdown();
    protected abstract void activate();
    protected abstract void deactivate();

    public synchronized void doStart() throws VcsException {
        if (started) return;
        start();
        started = true;
    }

    public synchronized void doActivate() {
        if (active) return;
        activate();
        active = true;
    }

    public synchronized void doDeactivate() {
        if (!active) return;
        deactivate();
        active = false;
    }

    public synchronized void doShutdown() {
        doDeactivate();
        if (!started) return;
        shutdown();
        started = false;
    }
}

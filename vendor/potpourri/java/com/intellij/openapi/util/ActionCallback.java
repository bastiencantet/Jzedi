package com.intellij.openapi.util;

import com.intellij.openapi.Disposable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** A single terminal outcome with optional counting of successful operations. */
public class ActionCallback implements Disposable {
    public static final ActionCallback DONE = new Done();
    public static final ActionCallback REJECTED = new Rejected();

    protected volatile String myError;
    private enum State { PENDING, DONE, REJECTED }
    private final String name;
    private final List<Runnable> handlers = new ArrayList<>();
    private volatile State state = State.PENDING;
    private int remaining;

    public ActionCallback() { this(null, 1); }
    public ActionCallback(String name) { this(name, 1); }
    public ActionCallback(int count) { this(null, count); }

    public ActionCallback(String name, int count) {
        this.name = name;
        remaining = count;
        if (count < 1) state = State.DONE;
    }

    private ActionCallback(State initial) {
        name = null;
        state = initial;
    }

    public static class Done extends ActionCallback {
        public Done() { super(State.DONE); }
    }

    public static class Rejected extends ActionCallback {
        public Rejected() { super(State.REJECTED); }
    }

    public boolean isDone() { return state == State.DONE; }
    public boolean isRejected() { return state == State.REJECTED; }
    public boolean isProcessed() { return state != State.PENDING; }
    public String getError() { return myError; }
    public void setDone() { finish(true, null, null); }
    public void setRejected() { finish(false, myError, null); }
    public ActionCallback reject(String error) { finish(false, error, null); return this; }

    final void finish(boolean success, String error, Runnable store) {
        List<Runnable> pending;
        synchronized (this) {
            if (isProcessed() || (success && --remaining > 0)) return;
            if (store != null) store.run();
            myError = error;
            state = success ? State.DONE : State.REJECTED;
            pending = List.copyOf(handlers);
            handlers.clear();
            notifyAll();
        }
        // Call outside the monitor. Handlers can register other callbacks and dispose this tree.
        Throwable failure = null;
        try {
            for (var handler : pending) {
                try { handler.run(); }
                catch (RuntimeException | Error cause) {
                    if (failure == null) failure = cause;
                    else if (failure != cause) failure.addSuppressed(cause);
                }
            }
        } finally {
            Disposer.dispose(this);
        }
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error fatal) throw fatal;
    }

    public final ActionCallback doWhenProcessed(Runnable action) {
        Objects.requireNonNull(action);
        synchronized (this) {
            if (!isProcessed()) {
                handlers.add(action);
                return this;
            }
        }
        action.run();
        return this;
    }

    public final ActionCallback doWhenDone(Runnable action) {
        Objects.requireNonNull(action);
        return doWhenProcessed(() -> { if (isDone()) action.run(); });
    }

    public final ActionCallback doWhenRejected(Runnable action) {
        Objects.requireNonNull(action);
        return doWhenProcessed(() -> { if (isRejected()) action.run(); });
    }

    public final ActionCallback doWhenRejected(Consumer<? super String> action) {
        Objects.requireNonNull(action);
        return doWhenRejected(() -> action.accept(getError()));
    }

    public final ActionCallback notifyWhenDone(ActionCallback target) {
        return doWhenDone(target.createSetDoneRunnable());
    }

    public final ActionCallback notifyWhenRejected(ActionCallback target) {
        return doWhenRejected(target::reject);
    }

    public ActionCallback notify(ActionCallback target) {
        return notifyWhenDone(target).notifyWhenRejected(target);
    }

    public final void processOnDone(Runnable action, boolean defer) {
        if (defer) doWhenDone(action);
        else action.run();
    }

    @Override public String toString() { return (name == null ? "ActionCallback" : name) + " [" + state + "]"; }
    @Override public void dispose() {}
    public Runnable createSetDoneRunnable() { return this::setDone; }

    public boolean waitFor(long timeoutMillis) {
        if (isProcessed()) return true;
        long start = System.nanoTime();
        long budget = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        try {
            synchronized (this) {
                while (!isProcessed()) {
                    if (timeoutMillis == -1) wait();
                    else {
                        long left = budget - (System.nanoTime() - start);
                        if (left <= 0) break;
                        TimeUnit.NANOSECONDS.timedWait(this, left);
                    }
                }
                if (isProcessed()) return true;
            }
            reject("Time limit exceeded");
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            reject(stopped.getMessage());
        }
        return false;
    }

    public static class Chunk {
        private final Set<ActionCallback> members = new LinkedHashSet<>();
        public void add(ActionCallback item) { members.add(Objects.requireNonNull(item)); }
        public boolean isEmpty() { return members.isEmpty(); }
        public int getSize() { return members.size(); }
        public ActionCallback create() { return combine(false); }
        public ActionCallback getWhenProcessed() { return combine(true); }

        private ActionCallback combine(boolean ignoreFailures) {
            if (members.isEmpty()) return DONE;
            var result = new ActionCallback(members.size());
            for (var item : List.copyOf(members)) {
                if (ignoreFailures) item.doWhenProcessed(result.createSetDoneRunnable());
                else item.notify(result);
            }
            return result;
        }
    }
}

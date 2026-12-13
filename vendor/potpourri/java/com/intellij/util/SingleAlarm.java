package com.intellij.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.util.Disposer;
import java.util.Objects;

/** One replaceable delayed request. A queued EDT callback must still own its ticket. */
public final class SingleAlarm implements Disposable {
    private final Runnable task;
    private final int delay;
    private final ModalityState modality;
    private final Alarm alarm;
    private Object pending;
    private boolean disposed;

    public SingleAlarm(Runnable task, int delay) {
        this(task, delay, (Disposable)null);
    }

    public SingleAlarm(Runnable task, int delay, Disposable parent) {
        this(task, delay, parent, Alarm.ThreadToUse.SWING_THREAD);
    }

    public SingleAlarm(Runnable task, int delay, Alarm.ThreadToUse thread, Disposable parent) {
        this(task, delay, parent, thread);
    }

    public SingleAlarm(Runnable task, int delay, Disposable parent, Alarm.ThreadToUse thread) {
        this(task, delay, parent, thread, ModalityState.defaultModalityState());
    }

    public SingleAlarm(Runnable task, int delay, Disposable parent, ModalityState modality) {
        this(task, delay, parent, Alarm.ThreadToUse.SWING_THREAD, modality);
    }

    public SingleAlarm(Runnable task, int delay, Disposable parent, Alarm.ThreadToUse thread, ModalityState modality) {
        this.task = Objects.requireNonNull(task);
        this.delay = delay;
        this.modality = Objects.requireNonNull(modality);
        alarm = new Alarm(Objects.requireNonNull(thread), this);
        if (parent != null) {
            try {
                Disposer.register(parent, this);
            } catch (RuntimeException failure) {
                Disposer.dispose(this);
                throw failure;
            }
        }
    }

    public synchronized boolean isDisposed() { return disposed; }
    public synchronized boolean isEmpty() { return pending == null; }
    public void request() { request(false); }
    public void request(boolean immediate) { schedule(immediate ? 0 : delay, false); }
    public void requestWithCustomDelay(int millis) { schedule(millis, false); }
    public void cancelAndRequest() { cancelAndRequest(false); }
    public void cancelAndRequest(boolean immediate) { schedule(immediate ? 0 : delay, true); }
    public static void cancelAndRequest$default(SingleAlarm self, boolean immediate, int mask, Object marker) {
        self.cancelAndRequest((mask & 1) == 0 && immediate);
    }

    private synchronized void schedule(int millis, boolean replace) {
        if (disposed || (!replace && pending != null)) return;
        if (pending != null) cancel();
        Object ticket = new Object();
        pending = ticket;
        try {
            alarm.addRequest(() -> {
                synchronized (this) {
                    if (disposed || pending != ticket) return;
                    pending = null;
                }
                task.run();
            }, millis, modality);
        } catch (RuntimeException failure) {
            pending = null;
            throw failure;
        }
    }

    public void cancel() { cancelAllRequests(); }

    public synchronized int cancelAllRequests() {
        if (pending == null) return 0;
        pending = null;
        alarm.cancelAllRequests();
        return 1;
    }

    @Override public synchronized void dispose() {
        if (disposed) return;
        disposed = true;
        cancel();
        alarm.dispose();
    }
}

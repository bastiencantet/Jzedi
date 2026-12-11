package com.intellij.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.util.Disposer;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class Alarm implements Disposable {
    public enum ThreadToUse { SWING_THREAD, POOLED_THREAD }

    private final ThreadToUse thread;
    private final Set<Request> pending = new HashSet<>();

    private static final class Request {
        ScheduledFuture<?> future;
    }

    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, work -> {
        var worker = new Thread(work, "Bridge alarm");
        worker.setDaemon(true);
        worker.setContextClassLoader(Alarm.class.getClassLoader());
        return worker;
    });

    public Alarm(ThreadToUse thread) {
        this(thread, Disposer.newDisposable("Window alarm"));
    }

    public Alarm(ThreadToUse thread, Disposable parent) {
        this.thread = thread;
        executor.setRemoveOnCancelPolicy(true);
        executor.setKeepAliveTime(1, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        Disposer.register(parent, this);
    }

    public void addRequest(Runnable request, int delayMillis) {
        addRequest(request, delayMillis, ModalityState.defaultModalityState());
    }

    public synchronized void addRequest(Runnable request, int delayMillis, ModalityState modality) {
        if (executor.isShutdown()) return;
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        var ticket = new Request();
        pending.add(ticket);
        Runnable task = () -> {
            synchronized (this) {
                if (!pending.remove(ticket)) return;
            }
            var current = Thread.currentThread();
            var previous = current.getContextClassLoader();
            try {
                current.setContextClassLoader(loader);
                request.run();
            } catch (RuntimeException | LinkageError failure) {
                potpourri.WindowPool.reportLoggedError("Scheduled request failed", failure);
            } finally {
                current.setContextClassLoader(previous);
            }
        };
        ticket.future = executor.schedule(() -> {
            if (thread == ThreadToUse.SWING_THREAD) {
                ApplicationManager.getApplication().invokeLater(task, modality);
            } else {
                task.run();
            }
        }, delayMillis, TimeUnit.MILLISECONDS);
    }

    public synchronized int cancelAllRequests() {
        int count = pending.size();
        for (var request : pending) request.future.cancel(false);
        pending.clear();
        return count;
    }

    public synchronized void dispose() {
        cancelAllRequests();
        executor.shutdownNow();
    }
}

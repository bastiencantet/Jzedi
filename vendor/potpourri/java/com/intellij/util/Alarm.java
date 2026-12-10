package com.intellij.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

public final class Alarm implements Disposable {
    public enum ThreadToUse { SWING_THREAD, POOLED_THREAD }

    private final ThreadToUse thread;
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
        executor.setKeepAliveTime(1, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        Disposer.register(parent, this);
    }

    public synchronized void addRequest(Runnable request, int delayMillis) {
        if (executor.isShutdown()) return;
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        Runnable task = () -> {
            if (executor.isShutdown()) return;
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
        executor.schedule(() -> {
            if (thread == ThreadToUse.SWING_THREAD) SwingUtilities.invokeLater(task);
            else task.run();
        }, delayMillis, TimeUnit.MILLISECONDS);
    }

    public synchronized void dispose() { executor.shutdownNow(); }
}

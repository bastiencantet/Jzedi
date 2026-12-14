package com.intellij.openapi.progress.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import potpourri.WindowPool;

public final class BackgroundTaskUtil {
    private BackgroundTaskUtil() {}

    public static ProgressIndicator executeOnPooledThread(Disposable parent, Runnable operation) {
        return execute(AppExecutorUtil.getAppExecutorService(), parent, operation);
    }

    public static ProgressIndicator execute(Executor executor, Disposable parent, Runnable operation) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(parent);
        Objects.requireNonNull(operation);
        var owner = WindowPool.pluginCallerLoader();
        var application = ApplicationManager.getApplication();
        var queued = new AtomicReference<>(operation);
        var indicator = new EmptyProgressIndicator();
        var finished = new java.util.concurrent.atomic.AtomicBoolean();
        Disposable cancellation = () -> {
            queued.set(null);
            if (!finished.get()) indicator.cancel();
        };
        if (application.isDisposed() || WindowPool.isWindowDisposed(owner) || !Disposer.tryRegister(parent, cancellation)) {
            cancellation.dispose();
            return indicator;
        }

        Runnable run = () -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(owner);
                var work = queued.getAndSet(null);
                if (work == null || indicator.isCanceled() || application.isDisposed()
                        || WindowPool.isWindowDisposed(owner) || Disposer.isDisposed(parent)) {
                    indicator.cancel();
                    return;
                }
                indicator.start();
                ProgressManager.getInstance().runProcess(work, indicator);
                finished.set(true);
            } catch (ProcessCanceledException canceled) {
                indicator.cancel();
            } finally {
                try {
                    indicator.stop();
                    if (application.isDisposed() || WindowPool.isWindowDisposed(owner)) cancellation.dispose();
                    else Disposer.dispose(cancellation);
                } finally {
                    thread.setContextClassLoader(previous);
                }
            }
        };
        try {
            executor.execute(run);
        } catch (RuntimeException | Error failure) {
            Disposer.dispose(cancellation);
            throw failure;
        }
        return indicator;
    }
}

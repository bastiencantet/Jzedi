package com.intellij.util.concurrency;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.util.ConcurrencyUtil;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;

public final class AppExecutorUtil {
    private AppExecutorUtil() {}

    public static ExecutorService getAppExecutorService() {
        return getAppExecutorService(ApplicationManager.getApplication());
    }

    public static ExecutorService getAppExecutorService(Application application) {
        return application.getService(PluginExecutor.class).pooled;
    }

    public static ScheduledExecutorService getAppScheduledExecutorService() {
        return ApplicationManager.getApplication().getService(PluginExecutor.class).scheduled;
    }

    public static final class PluginExecutor implements Disposable {
        // The application pool also runs blocking plugin reads that may live as long as a tool window.
        private final ExecutorService pooled = Executors.newCachedThreadPool(
                ConcurrencyUtil.newNamedThreadFactory("Plugin application executor", true, Thread.NORM_PRIORITY));
        private final ScheduledThreadPoolExecutor scheduled = new ScheduledThreadPoolExecutor(
                2, ConcurrencyUtil.newNamedThreadFactory("Plugin scheduled executor", true, Thread.NORM_PRIORITY));

        public PluginExecutor() { scheduled.setRemoveOnCancelPolicy(true); }
        @Override public void dispose() {
            cancelPending(scheduled);
            cancelPending(pooled);
        }

        private static void cancelPending(ExecutorService executor) {
            for (var pending : executor.shutdownNow()) {
                if (pending instanceof Future<?> future) future.cancel(false);
            }
        }
    }
}

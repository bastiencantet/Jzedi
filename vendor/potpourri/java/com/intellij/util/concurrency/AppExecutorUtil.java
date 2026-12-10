package com.intellij.util.concurrency;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.util.ConcurrencyUtil;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;

public final class AppExecutorUtil {
    private AppExecutorUtil() {}

    public static ExecutorService getAppExecutorService() {
        return getAppScheduledExecutorService();
    }

    public static ExecutorService getAppExecutorService(Application application) {
        return application.getService(PluginExecutor.class).executor;
    }

    public static ScheduledExecutorService getAppScheduledExecutorService() {
        return ApplicationManager.getApplication().getService(PluginExecutor.class).executor;
    }

    public static final class PluginExecutor implements Disposable {
        private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(
                2, ConcurrencyUtil.newNamedThreadFactory("Plugin application executor", true, Thread.NORM_PRIORITY));

        public PluginExecutor() { executor.setRemoveOnCancelPolicy(true); }
        @Override public void dispose() {
            for (var pending : executor.shutdownNow()) {
                if (pending instanceof Future<?> future) future.cancel(false);
            }
        }
    }
}

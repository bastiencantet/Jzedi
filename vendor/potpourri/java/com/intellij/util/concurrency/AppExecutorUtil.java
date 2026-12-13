package com.intellij.util.concurrency;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class AppExecutorUtil {
    private AppExecutorUtil() {}

    public static ExecutorService getAppExecutorService() {
        return getAppExecutorService(ApplicationManager.getApplication());
    }

    public static ExecutorService getAppExecutorService(Application application) {
        return application.getService(PluginExecutor.class).pooled;
    }

    public static ExecutorService getAppBlockingIoExecutor(Application application) {
        return application.getService(PluginExecutor.class).blockingIo;
    }

    public static ScheduledExecutorService getAppScheduledExecutorService() {
        return ApplicationManager.getApplication().getService(PluginExecutor.class).scheduled;
    }

    public static final class PluginExecutor implements Disposable {
        private final ClassLoader loader = potpourri.WindowPool.pluginCallerLoader();
        private final AtomicInteger livePools = new AtomicInteger(3);
        private final CompletableFuture<Void> terminated = new CompletableFuture<>();
        // Commands may wait on other application tasks. Leave room for dependent work.
        private final ThreadPoolExecutor pooled = new ThreadPoolExecutor(4, 4, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), factory("Plugin application executor", false)) {
                @Override protected void terminated() { poolTerminated(); }
            };
        // Console reads can last for the entire session. They use a separate, bounded pool.
        private final ExecutorService blockingIo = new ThreadPoolExecutor(0, 8, 15, TimeUnit.SECONDS,
            new SynchronousQueue<>(), factory("Plugin blocking I/O", true)) {
                @Override protected void terminated() { poolTerminated(); }
            };
        private final ScheduledThreadPoolExecutor scheduled = new ScheduledThreadPoolExecutor(
            2, factory("Plugin scheduled executor", false)) {
                @Override protected void terminated() { poolTerminated(); }
            };

        public PluginExecutor() {
            pooled.allowCoreThreadTimeOut(true);
            scheduled.setRemoveOnCancelPolicy(true);
        }

        private ThreadFactory factory(String name, boolean preferVirtual) {
            var virtual = preferVirtual ? virtualFactory(name) : null;
            var sequence = new AtomicInteger();
            return task -> {
                var thread = virtual == null
                    ? new Thread(null, task, name + " " + sequence.incrementAndGet(), 0, false)
                    : virtual.newThread(task);
                if (virtual == null) thread.setDaemon(true);
                thread.setContextClassLoader(loader);
                return thread;
            };
        }

        private static ThreadFactory virtualFactory(String name) {
            try {
                var builder = Thread.class.getMethod("ofVirtual").invoke(null);
                var type = Class.forName("java.lang.Thread$Builder");
                type.getMethod("name", String.class, long.class).invoke(builder, name + " ", 1L);
                type.getMethod("inheritInheritableThreadLocals", boolean.class).invoke(builder, false);
                return (ThreadFactory) type.getMethod("factory").invoke(builder);
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }

        public CompletableFuture<Void> termination() { return terminated.copy(); }

        private void poolTerminated() {
            if (livePools.decrementAndGet() == 0) terminated.complete(null);
        }

        @Override public void dispose() {
            cancelPending(scheduled);
            cancelPending(pooled);
            cancelPending(blockingIo);
        }

        private static void cancelPending(ExecutorService executor) {
            for (var pending : executor.shutdownNow()) {
                if (pending instanceof Future<?> future) future.cancel(false);
            }
        }
    }
}

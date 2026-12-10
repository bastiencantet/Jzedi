package com.intellij.execution.process;

import java.util.concurrent.*;

public final class ProcessIOExecutorService {
    private ProcessIOExecutorService() {}

    // Do not retain a closed window's class loader on idle worker threads.
    public static final ExecutorService INSTANCE = new ThreadPoolExecutor(
        0, 16, 15, TimeUnit.SECONDS, new SynchronousQueue<>(), task -> {
            Thread thread = new Thread(null, task, "Plugin process I/O", 0, false);
            thread.setDaemon(true);
            thread.setContextClassLoader(ProcessIOExecutorService.class.getClassLoader());
            return thread;
        });
}

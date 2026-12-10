package com.intellij.util.concurrency;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;
import potpourri.ActionQueue;

public abstract class EdtExecutorService extends AbstractExecutorService {
    private static final EdtExecutorService INSTANCE = new EdtExecutorService() {
        @Override public void execute(Runnable command) {
            Objects.requireNonNull(command);
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            ActionQueue.invokeLater(() -> {
                Thread thread = Thread.currentThread();
                ClassLoader previous = thread.getContextClassLoader();
                try {
                    thread.setContextClassLoader(loader);
                    command.run();
                } finally {
                    thread.setContextClassLoader(previous);
                }
            });
        }

        @Override public void shutdown() {
            throw new UnsupportedOperationException("The application owns the EDT");
        }

        @Override public List<Runnable> shutdownNow() {
            throw new UnsupportedOperationException("The application owns the EDT");
        }

        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return false; }
    };

    public static EdtExecutorService getInstance() { return INSTANCE; }
}

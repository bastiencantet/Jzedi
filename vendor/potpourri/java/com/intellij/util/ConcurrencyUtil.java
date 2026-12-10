package com.intellij.util;

import java.util.Objects;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class ConcurrencyUtil {
    private ConcurrencyUtil() {}

    public static ThreadFactory newNamedThreadFactory(String name, boolean daemon, int priority) {
        Objects.requireNonNull(name);
        if (priority < Thread.MIN_PRIORITY || priority > Thread.MAX_PRIORITY) {
            throw new IllegalArgumentException("Invalid thread priority");
        }
        var sequence = new AtomicInteger();
        return task -> {
            var thread = new Thread(task, name + " " + sequence.incrementAndGet());
            thread.setDaemon(daemon);
            thread.setPriority(priority);
            return thread;
        };
    }
}

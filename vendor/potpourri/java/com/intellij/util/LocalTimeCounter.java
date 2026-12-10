package com.intellij.util;

public final class LocalTimeCounter {
    private static final java.util.concurrent.atomic.AtomicLong ticks = new java.util.concurrent.atomic.AtomicLong();
    private LocalTimeCounter() {}
    public static long currentTime() { return ticks.incrementAndGet(); }
}

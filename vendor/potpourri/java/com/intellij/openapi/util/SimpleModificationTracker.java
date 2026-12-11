package com.intellij.openapi.util;

import java.util.concurrent.atomic.AtomicLong;

public class SimpleModificationTracker implements ModificationTracker {
    private final AtomicLong count = new AtomicLong();

    public void incModificationCount() { count.incrementAndGet(); }
    @Override public long getModificationCount() { return count.get(); }
}

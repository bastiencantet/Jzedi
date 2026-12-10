package com.intellij.openapi.util;

@FunctionalInterface
public interface ModificationTracker {
    ModificationTracker NEVER_CHANGED = () -> 0;
    ModificationTracker EVER_CHANGED = new ModificationTracker() {
        private final java.util.concurrent.atomic.AtomicLong changes = new java.util.concurrent.atomic.AtomicLong();
        @Override public long getModificationCount() { return changes.incrementAndGet(); }
    };

    long getModificationCount();
}

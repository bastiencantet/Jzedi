package com.intellij.openapi.util;

import java.util.Objects;

/** Combines explicit invalidation with a tracked dependency. */
public final class CompositeModificationTracker extends SimpleModificationTracker {
    private final ModificationTracker dependency;

    public CompositeModificationTracker(ModificationTracker dependency) {
        this.dependency = Objects.requireNonNull(dependency);
    }

    @Override public long getModificationCount() {
        return dependency.getModificationCount() + super.getModificationCount();
    }
}

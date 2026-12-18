package com.intellij.codeInsight.completion;

import java.util.Objects;

public final class OffsetKey {
    private final String name;
    private final boolean movableToRight;

    private OffsetKey(String name, boolean movableToRight) {
        this.name = Objects.requireNonNull(name);
        this.movableToRight = movableToRight;
    }

    public static OffsetKey create(String name) { return create(name, true); }
    public static OffsetKey create(String name, boolean movableToRight) { return new OffsetKey(name, movableToRight); }
    public boolean isMovableToRight() { return movableToRight; }
    @Override public String toString() { return name; }
}

package com.intellij.openapi.editor;

import java.util.concurrent.atomic.AtomicLong;

public final class FoldingGroup {
    private static final AtomicLong ids = new AtomicLong();
    private final long id = ids.incrementAndGet();
    private final String name;
    private FoldingGroup(String name) { this.name = name; }
    public static FoldingGroup newGroup(String name) { return new FoldingGroup(name); }
    public long getId() { return id; }
    @Override public String toString() { return name; }
}

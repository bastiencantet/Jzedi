package com.intellij.psi.stubs;

import com.intellij.psi.PsiElement;

import java.util.Objects;

/** A named key for an occurrence emitted to an IndexSink. */
public final class StubIndexKey<K, P extends PsiElement> {
    private final String name;

    private StubIndexKey(String name) { this.name = Objects.requireNonNull(name); }

    public static <K, P extends PsiElement> StubIndexKey<K, P> createIndexKey(String name) {
        return new StubIndexKey<>(name);
    }

    public String getName() { return name; }

    @Override public boolean equals(Object other) {
        return other instanceof StubIndexKey<?, ?> key && name.equals(key.name);
    }

    @Override public int hashCode() { return name.hashCode(); }
    @Override public String toString() { return name; }
}

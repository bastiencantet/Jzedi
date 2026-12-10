package com.intellij.openapi.vcs;

import java.util.Objects;

public final class VcsKey {
    private final String name;

    VcsKey(String name) {
        this.name = Objects.requireNonNull(name);
    }

    public String getName() { return name; }

    @Override public boolean equals(Object other) {
        return other instanceof VcsKey key && name.equals(key.name);
    }

    @Override public int hashCode() { return name.hashCode(); }
    @Override public String toString() { return name; }
}

package com.intellij.openapi.vcs.changes;

import java.util.Collection;
import java.util.List;

/** Immutable view of the project's default list of working-tree changes. */
public class LocalChangeList {
    private final List<Change> changes;

    LocalChangeList(List<Change> changes) { this.changes = List.copyOf(changes); }

    public Collection<Change> getChanges() { return changes; }
    public String getName() { return "Default"; }
    public boolean isDefault() { return true; }
}

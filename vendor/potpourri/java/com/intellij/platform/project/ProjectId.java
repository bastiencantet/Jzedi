package com.intellij.platform.project;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import java.lang.ref.WeakReference;
import potpourri.WindowPool;

/** Local RPC identity owned by an open window. This type has no wire representation. */
public final class ProjectId {
    private static final Key<Object> IDENTITY = Key.create("potpourri.local.rpc.project.identity");

    private final WeakReference<ClassLoader> owner;
    private final WeakReference<Project> project;
    private final Object identity;

    public ProjectId(Project project) {
        var caller = WindowPool.callerWindowOwner();
        boolean own = caller != null && project != null && !project.isDisposed()
                && WindowPool.windowProjectOf(caller) == project;
        owner = new WeakReference<>(own ? caller : null);
        this.project = new WeakReference<>(own ? project : null);
        // Equality survives disposal without keeping the project or its loader alive.
        identity = own ? project.putUserDataIfAbsent(IDENTITY, new Object()) : null;
    }

    public Project project() {
        var boundOwner = owner.get();
        if (boundOwner == null || WindowPool.callerWindowOwner() != boundOwner) return null;
        var boundProject = project.get();
        if (boundProject == null || boundProject.isDisposed() || WindowPool.windowProjectOf(boundOwner) != boundProject)
            return null;
        return boundProject;
    }

    @Override public boolean equals(Object other) {
        return this == other || (identity != null && other instanceof ProjectId id && identity == id.identity);
    }

    @Override public int hashCode() {
        return System.identityHashCode(identity == null ? this : identity);
    }

    @Override public String toString() { return "Local project identity"; }
}

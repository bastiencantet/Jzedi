package com.intellij.platform.util.coroutines;

import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.CoroutineName;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.JobKt;
import kotlinx.coroutines.SupervisorKt;
import java.util.Objects;

public final class CoroutineScopeKt {
    private CoroutineScopeKt() {}

    public static void requireNoJob(CoroutineContext context) {
        if (context.get(Job.Key) != null) {
            throw new IllegalArgumentException("Child context cannot override the parent job");
        }
    }

    private static CoroutineScope create(CoroutineScope parent, CoroutineContext context, boolean supervisor) {
        requireNoJob(context);
        CoroutineContext inherited = parent.getCoroutineContext().plus(context);
        Job owner = (Job) inherited.get(Job.Key);
        Job child = supervisor ? SupervisorKt.SupervisorJob(owner) : JobKt.Job(owner);
        return kotlinx.coroutines.CoroutineScopeKt.CoroutineScope(inherited.plus(child));
    }

    public static CoroutineScope childScope(CoroutineScope parent, String name, CoroutineContext context, boolean supervisor) {
        return create(parent, context.plus(new CoroutineName(Objects.requireNonNull(name))), supervisor);
    }

    public static CoroutineScope childScope$default(CoroutineScope parent, String name, CoroutineContext context,
                                                    boolean supervisor, int mask, Object marker) {
        return childScope(parent, name, (mask & 2) != 0 ? EmptyCoroutineContext.INSTANCE : context,
                          (mask & 4) != 0 || supervisor);
    }

    public static CoroutineScope childScope(CoroutineScope parent, CoroutineContext context, boolean supervisor) {
        return create(parent, context, supervisor);
    }

    public static CoroutineScope childScope$default(CoroutineScope parent, CoroutineContext context,
                                                    boolean supervisor, int mask, Object marker) {
        return childScope(parent, (mask & 1) != 0 ? EmptyCoroutineContext.INSTANCE : context,
                          (mask & 2) != 0 || supervisor);
    }
}

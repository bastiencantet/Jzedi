package com.intellij.collaboration.async;

import com.intellij.openapi.Disposable;
import com.intellij.util.CoroutineScopeKt;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.reflect.KClass;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;

public final class CoroutineUtilKt {
    private CoroutineUtilKt() {}

    public static CoroutineScope childScope(CoroutineScope parent, KClass<?> owner,
                                            CoroutineContext context, boolean supervisor) {
        String name = owner.getQualifiedName();
        return com.intellij.platform.util.coroutines.CoroutineScopeKt.childScope(
                parent, name == null ? owner.toString() : name, context, supervisor);
    }

    public static CoroutineScope childScope$default(CoroutineScope parent, KClass<?> owner,
            CoroutineContext context, boolean supervisor, int mask, Object marker) {
        return childScope(parent, owner, (mask & 2) != 0 ? EmptyCoroutineContext.INSTANCE : context,
                (mask & 4) != 0 || supervisor);
    }

    public static CoroutineScope cancelledWith(CoroutineScope scope, Disposable parent) {
        Job job = (Job)scope.getCoroutineContext().get(Job.Key);
        if (job == null) throw new IllegalArgumentException("Expected a scope with a Job");
        CoroutineScopeKt.cancelOnDispose(job, parent);
        return scope;
    }
}

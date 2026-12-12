package com.intellij.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import kotlin.Unit;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;

public final class CoroutineScopeKt {
    private CoroutineScopeKt() {}

    public static void cancelOnDispose(Job job, Disposable parent) {
        var owner = potpourri.WindowPool.pluginCallerLoader();
        var pending = new AtomicReference<>(Objects.requireNonNull(job));
        Disposable binding = () -> {
            Job active = pending.getAndSet(null);
            if (active != null) active.cancel((CancellationException)null);
        };
        Disposer.register(parent, binding);
        job.invokeOnCompletion(failure -> {
            pending.set(null);
            disposeInScope(owner, binding);
            return Unit.INSTANCE;
        });
    }

    public static void cancelOnDispose(Job job, Disposable parent, boolean ignored) { cancelOnDispose(job, parent); }

    public static void cancelOnDispose$default(Job job, Disposable parent, boolean legacy, int mask, Object marker) {
        cancelOnDispose(job, parent, (mask & 2) != 0 || legacy);
    }

    public static void disposeOnCompletion(Disposable resource, CoroutineScope scope) {
        Job job = (Job)scope.getCoroutineContext().get(Job.Key);
        if (job == null) throw new IllegalArgumentException("Expected a scope with a Job");
        var owner = potpourri.WindowPool.pluginCallerLoader();
        var pending = new AtomicReference<>(Objects.requireNonNull(resource));
        var listener = job.invokeOnCompletion(failure -> {
            var active = pending.getAndSet(null);
            if (active != null) disposeInScope(owner, active);
            return Unit.INSTANCE;
        });
        if (!Disposer.tryRegister(resource, () -> {
            pending.set(null);
            listener.dispose();
        })) {
            pending.set(null);
            listener.dispose();
        }
    }

    public static void attachAsChildTo(Disposable resource, CoroutineScope scope) {
        disposeOnCompletion(resource, scope);
    }

    public static Disposable asDisposable(CoroutineScope scope) {
        var resource = Disposer.newDisposable("Disposable from coroutine scope");
        disposeOnCompletion(resource, scope);
        return resource;
    }

    private static void disposeInScope(ClassLoader owner, Disposable resource) {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(owner);
            Disposer.dispose(resource);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}

package com.intellij.openapi.application;

import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.JobKt;
import kotlinx.coroutines.ThreadContextElement;

/** Restore the window's service registry across dispatcher switches without retaining it on pooled threads. */
public final class PluginLoaderContext extends AbstractCoroutineContextElement implements ThreadContextElement<PluginLoaderContext.State> {
    private static final CoroutineContext.Key KEY = new CoroutineContext.Key() {};
    private final ClassLoader loader;

    private final com.intellij.openapi.util.Disposer serviceTree;

    public PluginLoaderContext(ClassLoader loader) { this(loader, null); }

    PluginLoaderContext(ClassLoader loader, com.intellij.openapi.util.Disposer tree) {
        super(KEY);
        this.loader = loader;
        this.serviceTree = tree;
    }

    static boolean belongsTo(CoroutineContext context, ClassLoader owner) {
        var element = (PluginLoaderContext) context.get(KEY);
        return owner != null && element != null && element.loader == owner;
    }

    public <T> T onModalWorker(java.util.concurrent.Callable<T> operation) throws Exception {
        return ServiceCoroutineScope.onModalWorker(loader, operation);
    }

    public CoroutineContext forModalProject(com.intellij.openapi.project.Project project) {
        return ServiceActionExecution.ConfirmationContext.attachForProject(project, this);
    }

    record State(ClassLoader loader, Runnable cancellationCheck) {}

    public State updateThreadContext(CoroutineContext context) {
        Thread thread = Thread.currentThread();
        Job job = (Job) context.get(Job.Key);
        Runnable check = job == null ? null : () -> JobKt.ensureActive(job);
        // Only a service job that was already running when the window closed can finish
        // attaching resources. A cleanup job or a borrowed class loader is not enough.
        if (job != null && serviceTree != null && !potpourri.WindowPool.isWindowDisposed(loader))
            check = CoroutineCancellation.track(check, serviceTree);
        Runnable previousCheck = CoroutineCancellation.install(check);
        var previous = new State(thread.getContextClassLoader(), previousCheck);
        thread.setContextClassLoader(loader);
        return previous;
    }

    public void restoreThreadContext(CoroutineContext context, State previous) {
        Thread.currentThread().setContextClassLoader(previous.loader());
        CoroutineCancellation.install(previous.cancellationCheck());
    }
}

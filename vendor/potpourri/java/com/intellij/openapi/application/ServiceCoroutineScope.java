package com.intellij.openapi.application;

import kotlin.Unit;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.SupervisorKt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Attach work started by a Services action to that invocation's lifetime. */
final class ServiceCoroutineScope implements CoroutineScope {
    private record Cleanup(ServiceCoroutineScope scope, CoroutineContext context) {}
    private static final ThreadLocal<Cleanup> cleanup = new ThreadLocal<>();
    private final ApplicationManager owner;
    private final CoroutineContext context;

    ServiceCoroutineScope(ApplicationManager owner, Object context) {
        this.owner = owner;
        this.context = (CoroutineContext) context;
    }

    @Override public CoroutineContext getCoroutineContext() {
        var disposal = cleanup.get();
        if (disposal != null && disposal.scope() == this) return disposal.context();
        var action = ServiceActionExecution.forOwner(owner);
        if (action == null) return context;
        if (action.context() instanceof CoroutineContext active) return active;

        var job = SupervisorKt.SupervisorJob((Job) context.get(Job.Key));
        var active = ServiceActionExecution.ConfirmationContext.attach(action, context.plus(job));
        job.invokeOnCompletion(failure -> {
            action.finished();
            return Unit.INSTANCE;
        });
        action.attach(active, job::complete);
        return active;
    }

    CompletableFuture<Void> disposeResources(Runnable dispose) {
        var work = (Job) context.get(Job.Key);
        var workFinished = new CompletableFuture<Void>();
        work.invokeOnCompletion(failure -> {
            workFinished.complete(null);
            return Unit.INSTANCE;
        });
        work.cancel(null);
        // Existing actions use the window job. Disposal callbacks can start their own bounded cleanup.
        var job = SupervisorKt.SupervisorJob(null);
        var finished = new CompletableFuture<Void>();
        job.invokeOnCompletion(failure -> {
            finished.complete(null);
            return Unit.INSTANCE;
        });

        var previous = cleanup.get();
        Throwable teardownFailure = null;
        cleanup.set(new Cleanup(this, context.plus(job)));
        try {
            dispose.run();
        } catch (RuntimeException | LinkageError failure) {
            teardownFailure = failure;
        } finally {
            if (previous == null) cleanup.remove();
            else cleanup.set(previous);
            job.complete();
        }

        var failure = teardownFailure;
        // Cancelling a job does not finish its children's cancellation handlers.
        return CompletableFuture.allOf(workFinished, finished).orTimeout(3, TimeUnit.SECONDS).handle((done, deadline) -> {
            if (deadline != null) job.cancel(null);
            if (failure != null) throw new java.util.concurrent.CompletionException(failure);
            return null;
        });
    }
}

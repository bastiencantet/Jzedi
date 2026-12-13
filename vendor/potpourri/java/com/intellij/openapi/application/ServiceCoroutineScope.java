package com.intellij.openapi.application;

import kotlin.Unit;
import kotlin.coroutines.ContinuationInterceptor;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.CoroutineDispatcher;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.SupervisorKt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Attach work started by a Services action to that invocation's lifetime. */
final class ServiceCoroutineScope implements CoroutineScope {
    private record Cleanup(ServiceCoroutineScope scope, CoroutineContext context) {}
    private static final ThreadLocal<Cleanup> cleanup = new ThreadLocal<>();
    private final ApplicationManager owner;
    private final CoroutineContext context;

    /**
     * A disposable can launch cleanup and immediately drop its last resource
     * reference. Let the default worker run the initial segment before returning
     * to that disposable. Never run plugin code inline on Swing, wait for a
     * suspended continuation or spend a separate timeout on each child.
     */
    private static final class CleanupDispatcher extends CoroutineDispatcher {
        private long remaining = TimeUnit.MILLISECONDS.toNanos(16);

        @Override public boolean isDispatchNeeded(CoroutineContext context) {
            return Dispatchers.getDefault().isDispatchNeeded(context);
        }

        @Override public void dispatch(CoroutineContext context, Runnable block) {
            var active = cleanup.get();
            var delegate = Dispatchers.getDefault();
            // Only the thread currently executing dispose() may use the handoff.
            if (active == null || active.context().get(ContinuationInterceptor.Key) != this || remaining == 0) {
                delegate.dispatch(context, block);
                return;
            }
            var firstSegment = new CountDownLatch(1);
            long start = System.nanoTime();
            delegate.dispatch(context, () -> {
                try { block.run(); }
                finally { firstSegment.countDown(); }
            });
            try {
                long left = remaining - (System.nanoTime() - start);
                if (left > 0) firstSegment.await(left, TimeUnit.NANOSECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                remaining = 0;
            } finally {
                remaining = Math.max(0, remaining - (System.nanoTime() - start));
            }
        }
    }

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

    CompletableFuture<Void> disposeResources(Runnable dispose, Supplier<CompletableFuture<Void>> ownedExecutors) {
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
        var teardown = context.plus(job);
        if (teardown.get(ContinuationInterceptor.Key) == null) {
            teardown = teardown.plus(new CleanupDispatcher());
        }
        cleanup.set(new Cleanup(this, teardown));
        try {
            dispose.run();
        } catch (RuntimeException | LinkageError failure) {
            teardownFailure = failure;
        } finally {
            if (previous == null) cleanup.remove();
            else cleanup.set(previous);
            job.complete();
        }

        // Cancelling a job does not finish its children's cancellation handlers.
        return ApplicationManager.awaitWindowDisposal(
                CompletableFuture.allOf(workFinished, finished, ownedExecutors.get()),
                teardownFailure, () -> job.cancel(null));
    }
}

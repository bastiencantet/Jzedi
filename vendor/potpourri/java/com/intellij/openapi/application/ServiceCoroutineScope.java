package com.intellij.openapi.application;

import kotlin.Unit;
import kotlin.coroutines.ContinuationInterceptor;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.CoroutineDispatcher;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.SupervisorKt;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Attach work started by a Services action to that invocation's lifetime. */
final class ServiceCoroutineScope implements CoroutineScope {
    private record Cleanup(ServiceCoroutineScope scope, CoroutineContext context) {}
    private static final ThreadLocal<Cleanup> cleanup = new ThreadLocal<>();
    private record ModalWorker(ClassLoader loader, InitialDispatcher dispatcher) {}
    private static final ThreadLocal<ModalWorker> modalWorker = new ThreadLocal<>();
    private final ApplicationManager owner;
    private final CoroutineContext context;

    /**
     * A blocking modal operation or a disposable can launch cleanup and then
     * immediately release a resource. Give the worker a bounded chance to run
     * the first segment. Never run the child inline, wait for a suspended
     * continuation or spend a separate timeout on each child.
     */
    private static final class InitialDispatcher extends CoroutineDispatcher {
        private long remaining = TimeUnit.MILLISECONDS.toNanos(16);

        @Override public boolean isDispatchNeeded(CoroutineContext context) {
            return Dispatchers.getDefault().isDispatchNeeded(context);
        }

        @Override public void dispatch(CoroutineContext context, Runnable block) {
            var active = cleanup.get();
            var delegate = Dispatchers.getDefault();
            var modal = modalWorker.get();
            // A coroutine can outlive its initiator. Never wait on a continuation
            // dispatched by a pooled thread or a different window.
            boolean initiating = active != null ? active.context().get(ContinuationInterceptor.Key) == this
                    : modal != null && modal.dispatcher() == this;
            if (!initiating || remaining == 0) {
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

    static <T> T onModalWorker(ClassLoader loader, Callable<T> operation) throws Exception {
        if (java.awt.EventQueue.isDispatchThread())
            throw new IllegalStateException("Modal progress requires a background worker");
        var previous = modalWorker.get();
        modalWorker.set(new ModalWorker(loader, new InitialDispatcher()));
        try {
            return operation.call();
        } finally {
            if (previous == null) modalWorker.remove();
            else modalWorker.set(previous);
        }
    }

    <T> T constructProjectService(java.lang.reflect.Constructor<T> constructor,
                                  com.intellij.openapi.project.Project project) throws ReflectiveOperationException {
        // An injected scope can launch a project subscription before the service
        // is published. Only that new scope bypasses the initiating UI action.
        class ConstructionScope implements CoroutineScope {
            private volatile Thread constructing = Thread.currentThread();

            @Override public CoroutineContext getCoroutineContext() {
                return constructing == Thread.currentThread() ? context : ServiceCoroutineScope.this.getCoroutineContext();
            }
        }
        var injected = new ConstructionScope();
        try {
            return constructor.newInstance(project, injected);
        } finally {
            injected.constructing = null;
        }
    }

    @Override public CoroutineContext getCoroutineContext() {
        var disposal = cleanup.get();
        if (disposal != null && disposal.scope() == this) return disposal.context();
        var action = ServiceActionExecution.forOwner(owner);
        if (action == null) {
            var modal = modalWorker.get();
            if (disposal == null && modal != null && context.get(ContinuationInterceptor.Key) == null
                    && PluginLoaderContext.belongsTo(context, modal.loader())) {
                return context.plus(modal.dispatcher());
            }
            return context;
        }
        if (action.context() instanceof CoroutineContext active)
            return ServiceActionExecution.ClipboardContext.attach(action, active);

        var job = SupervisorKt.SupervisorJob((Job) context.get(Job.Key));
        var active = ServiceActionExecution.ConfirmationContext.attach(action, context.plus(job));
        job.invokeOnCompletion(failure -> {
            action.finished(failure == null);
            return Unit.INSTANCE;
        });
        action.attach(active, job::complete);
        return ServiceActionExecution.ClipboardContext.attach(action, active);
    }

    Job launchObservation(kotlin.jvm.functions.Function2<? super CoroutineScope,
            ? super kotlin.coroutines.Continuation<? super Unit>, ?> collect) {
        // Explicit subscriptions outlive the initiating action and end with the window job.
        return kotlinx.coroutines.BuildersKt.launch(() -> context, kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                kotlinx.coroutines.CoroutineStart.DEFAULT, collect);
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
            teardown = teardown.plus(new InitialDispatcher());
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

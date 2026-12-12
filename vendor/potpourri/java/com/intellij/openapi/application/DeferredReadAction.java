package com.intellij.openapi.application;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiDocumentManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.concurrency.AsyncPromise;
import org.jetbrains.concurrency.CancellablePromise;

final class DeferredReadAction<T> implements NonBlockingReadAction<T> {
    private static final int MAX_ATTEMPTS = 3;
    private final Callable<? extends T> operation;
    private final List<Project> documents;
    private final List<Project> smartProjects;
    private final List<BooleanSupplier> expirations;
    private final List<Disposable> parents;
    private final ProgressIndicator indicator;
    private final Delivery<T> delivery;
    private final List<Object> identity;

    private record Delivery<T>(ModalityState modality, Consumer<? super T> consumer) {}
    private record Snapshot<T>(T value, long revision) {}

    DeferredReadAction(Callable<? extends T> operation) {
        this(Objects.requireNonNull(operation), List.of(), List.of(), List.of(), List.of(), null, null, List.of());
    }

    private DeferredReadAction(Callable<? extends T> operation, List<Project> documents, List<Project> smartProjects,
            List<BooleanSupplier> expirations, List<Disposable> parents, ProgressIndicator indicator,
            Delivery<T> delivery, List<Object> identity) {
        this.operation = operation;
        this.documents = documents;
        this.smartProjects = smartProjects;
        this.expirations = expirations;
        this.parents = parents;
        this.indicator = indicator;
        this.delivery = delivery;
        this.identity = identity;
    }

    private static <E> List<E> adding(List<E> values, E extra) {
        var copy = new ArrayList<>(values);
        copy.add(Objects.requireNonNull(extra));
        return List.copyOf(copy);
    }

    @Override public NonBlockingReadAction<T> withDocumentsCommitted(Project project) {
        return new DeferredReadAction<>(operation, adding(documents, project), smartProjects, expirations, parents, indicator, delivery, identity);
    }

    @Override public NonBlockingReadAction<T> inSmartMode(Project project) {
        return new DeferredReadAction<>(operation, documents, adding(smartProjects, project), expirations, parents, indicator, delivery, identity);
    }

    @Override public NonBlockingReadAction<T> expireWhen(BooleanSupplier expired) {
        return new DeferredReadAction<>(operation, documents, smartProjects, adding(expirations, expired), parents, indicator, delivery, identity);
    }

    @Override public NonBlockingReadAction<T> expireWith(Disposable parent) {
        return new DeferredReadAction<>(operation, documents, smartProjects, expirations, adding(parents, parent), indicator, delivery, identity);
    }

    @Override public NonBlockingReadAction<T> wrapProgress(ProgressIndicator value) {
        return new DeferredReadAction<>(operation, documents, smartProjects, expirations, parents,
                Objects.requireNonNull(value), delivery, identity);
    }

    @Override public NonBlockingReadAction<T> finishOnUiThread(ModalityState modality, Consumer<? super T> consumer) {
        var callback = new Delivery<T>(Objects.requireNonNull(modality), Objects.requireNonNull(consumer));
        return new DeferredReadAction<>(operation, documents, smartProjects, expirations, parents, indicator, callback, identity);
    }

    @Override public NonBlockingReadAction<T> coalesceBy(Object... keys) {
        if (keys.length == 0) throw new IllegalArgumentException("A coalescing key is required");
        return new DeferredReadAction<>(operation, documents, smartProjects, expirations, parents, indicator, delivery, List.of(keys));
    }

    @Override public CancellablePromise<T> submit(Executor executor) {
        Objects.requireNonNull(executor);
        var app = (ApplicationManager) ApplicationManager.getApplication();
        var promise = new AsyncPromise<T>();
        var context = potpourri.WindowPool.pluginCallerLoader();
        if (app.isDisposed()) {
            promise.cancel();
            return promise;
        }
        var submission = new Submission(app, context, executor, promise);
        submission.stage(() -> {
            app.getService(PendingReads.class).register(identity, parents, promise);
            submission.start();
        });
        return promise;
    }

    @Override public T executeSynchronously() {
        if (delivery != null || !identity.isEmpty()) {
            throw new IllegalStateException("UI delivery and coalescing require submit");
        }
        var app = (ApplicationManager) ApplicationManager.getApplication();
        var promise = new AsyncPromise<T>();
        app.getService(PendingReads.class).register(List.of(), parents, promise);
        try {
            for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
                checkActive(app, promise);
                if (needsCommit()) {
                    if (app.isReadAccessAllowed() && (!app.isDispatchThread() || !app.isWriteAccessAllowed())) {
                        throw new IllegalStateException("Document commits cannot start from a read action");
                    }
                    ActionsKt.invokeAndWaitIfNeeded(ModalityState.defaultModalityState(), () -> {
                        commit(app, promise);
                        return null;
                    });
                }
                var snapshot = read(app, promise);
                if (snapshot != null) {
                    promise.setResult(snapshot.value());
                    return snapshot.value();
                }
            }
            throw new ProcessCanceledException();
        } catch (RuntimeException | Error failure) {
            promise.setError(failure);
            throw failure;
        } catch (Exception failure) {
            var wrapped = new IllegalStateException("Read action failed", failure);
            promise.setError(wrapped);
            throw wrapped;
        }
    }

    private boolean needsCommit() {
        return documents.stream().anyMatch(PsiDocumentManager::hasUncommittedDocuments);
    }

    private void commit(ApplicationManager app, AsyncPromise<T> promise) {
        checkActive(app, promise);
        if (needsCommit()) app.runWriteAction(() -> documents.forEach(PsiDocumentManager::commitIfAttached));
    }

    private Snapshot<T> read(ApplicationManager app, AsyncPromise<T> promise) throws Exception {
        return ReadAction.computeBlocking(() -> {
            checkActive(app, promise);
            if (needsCommit()) return null;
            var value = ProgressManager.getInstance().runProcess(() -> {
                try {
                    return operation.call();
                } catch (RuntimeException failure) {
                    throw failure;
                } catch (Exception failure) {
                    throw new java.util.concurrent.CompletionException(failure);
                }
            }, indicator);
            checkActive(app, promise);
            return new Snapshot<>(value, app.revision());
        });
    }

    private void checkActive(ApplicationManager app, AsyncPromise<T> promise) {
        if (app.isDisposed() || promise.isCancelled() || Thread.currentThread().isInterrupted()
                || documents.stream().anyMatch(Project::isDisposed)
                || smartProjects.stream().anyMatch(Project::isDisposed)
                || expirations.stream().anyMatch(BooleanSupplier::getAsBoolean)) {
            throw new ProcessCanceledException();
        }
        if (indicator != null) indicator.checkCanceled();
        if (smartProjects.stream().anyMatch(project -> DumbService.isDumb(project))) {
            throw new UnsupportedOperationException("The worker cannot wait for background indexing");
        }
    }

    private final class Submission {
        private final ApplicationManager app;
        private final ClassLoader loader;
        private final Executor executor;
        private final AsyncPromise<T> promise;
        private int attempts;

        Submission(ApplicationManager app, ClassLoader loader, Executor executor, AsyncPromise<T> promise) {
            this.app = app;
            this.loader = loader;
            this.executor = executor;
            this.promise = promise;
        }

        void start() {
            stage(() -> {
                checkActive(app, promise);
                if (++attempts > MAX_ATTEMPTS) throw new ProcessCanceledException();
                if (needsCommit()) {
                    app.invokeLater(() -> stage(() -> {
                        commit(app, promise);
                        scheduleRead();
                    }), ModalityState.defaultModalityState());
                } else {
                    scheduleRead();
                }
            });
        }

        private void scheduleRead() {
            executor.execute(() -> stage(() -> {
                var snapshot = read(app, promise);
                if (snapshot == null) {
                    start();
                } else if (delivery == null) {
                    promise.setResult(snapshot.value());
                } else {
                    app.invokeLater(() -> stage(() -> publish(snapshot)), delivery.modality());
                }
            }));
        }

        private void publish(Snapshot<T> snapshot) {
            checkActive(app, promise);
            if (!app.publishReadResult(snapshot.revision(), () -> {
                checkActive(app, promise);
                if (needsCommit()) throw new RetryRead();
                delivery.consumer().accept(snapshot.value());
            })) {
                start();
                return;
            }
            promise.setResult(snapshot.value());
        }

        private void stage(Step step) {
            if (promise.isDone()) return;
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try {
                step.run();
            } catch (RetryRead retry) {
                start();
            } catch (CancellationException canceled) {
                promise.cancel();
            } catch (java.util.concurrent.CompletionException failure) {
                promise.setError(failure.getCause() == null ? failure : failure.getCause());
            } catch (Exception | LinkageError failure) {
                promise.setError(failure);
            } catch (Error failure) {
                promise.setError(failure);
                throw failure;
            } finally {
                thread.setContextClassLoader(previous);
            }
        }
    }

    private static final class RetryRead extends RuntimeException {}

    @FunctionalInterface
    private interface Step { void run() throws Exception; }

    private static final class PendingReads implements Disposable {
        private final Set<AsyncPromise<?>> pending = new HashSet<>();
        private final Map<List<Object>, AsyncPromise<?>> byKey = new HashMap<>();
        private final Map<Disposable, Set<AsyncPromise<?>>> byParent = new IdentityHashMap<>();
        private boolean disposed;

        void register(List<Object> key, List<Disposable> parents, AsyncPromise<?> promise) {
            AsyncPromise<?> previous = null;
            synchronized (this) {
                if (disposed) {
                    promise.cancel();
                    return;
                }
                for (Disposable parent : parents) {
                    if (!byParent.containsKey(parent)) {
                        if (!Disposer.tryRegister(parent, () -> cancelParent(parent))) {
                            promise.cancel();
                            return;
                        }
                        byParent.put(parent, new HashSet<>());
                    }
                }
                pending.add(promise);
                for (Disposable parent : parents) byParent.get(parent).add(promise);
                if (!key.isEmpty()) previous = byKey.put(key, promise);
                promise.onProcessed(value -> unregister(key, parents, promise));
            }
            if (previous != null) previous.cancel();
        }

        private synchronized void unregister(List<Object> key, List<Disposable> parents, AsyncPromise<?> promise) {
            pending.remove(promise);
            byKey.remove(key, promise);
            for (Disposable parent : parents) {
                var promises = byParent.get(parent);
                if (promises != null) promises.remove(promise);
            }
        }

        private void cancelParent(Disposable parent) {
            Set<AsyncPromise<?>> promises;
            synchronized (this) { promises = byParent.remove(parent); }
            if (promises != null) promises.forEach(AsyncPromise::cancel);
        }

        @Override public void dispose() {
            List<AsyncPromise<?>> promises;
            synchronized (this) {
                disposed = true;
                promises = List.copyOf(pending);
                pending.clear();
                byKey.clear();
                byParent.clear();
            }
            promises.forEach(AsyncPromise::cancel);
        }
    }
}

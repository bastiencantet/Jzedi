package org.jetbrains.concurrency;

import com.intellij.util.Function;
import java.util.concurrent.*;
import java.util.function.Consumer;

public class AsyncPromise<T> implements CancellablePromise<T>, CompletablePromise<T> {
    private final CompletableFuture<T> result;

    public AsyncPromise() { this(new CompletableFuture<>()); }
    private AsyncPromise(CompletableFuture<T> result) { this.result = result; }

    @Override public void setResult(T value) { result.complete(value); }
    @Override public boolean setError(Throwable failure) { return result.completeExceptionally(failure); }
    public final boolean setError(String message) { return setError(new IllegalStateException(message)); }
    @Override public boolean isDone() { return result.isDone(); }
    @Override public boolean isCancelled() { return result.isCancelled(); }
    @Override public boolean cancel(boolean interrupt) { return result.cancel(interrupt); }
    @Override public void cancel() { cancel(false); }

    @Override public State getState() {
        if (!result.isDone()) return State.PENDING;
        return result.isCompletedExceptionally() ? State.REJECTED : State.SUCCEEDED;
    }

    @Override public T get() throws InterruptedException, ExecutionException { return result.get(); }
    @Override public T get(long timeout, TimeUnit unit)
            throws InterruptedException, ExecutionException, TimeoutException {
        return result.get(timeout, unit);
    }

    @Override public T blockingGet(int timeout, TimeUnit unit) throws TimeoutException, ExecutionException {
        try {
            return get(timeout, unit);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ExecutionException(interrupted);
        }
    }

    @Override public AsyncPromise<T> onSuccess(Consumer<? super T> handler) {
        result.thenAccept(handler);
        return this;
    }

    @Override public AsyncPromise<T> onError(Consumer<? super Throwable> handler) {
        result.whenComplete((value, error) -> {
            if (error != null) handler.accept(error instanceof CompletionException && error.getCause() != null
                                               ? error.getCause() : error);
        });
        return this;
    }

    @Override public AsyncPromise<T> onProcessed(Consumer<? super T> handler) {
        result.whenComplete((value, error) -> handler.accept(value));
        return this;
    }

    @Override public <R> Promise<R> then(Function<? super T, ? extends R> transform) {
        return new AsyncPromise<>(result.thenApply(transform));
    }

    @Override public <R> Promise<R> thenAsync(Function<? super T, ? extends Promise<R>> transform) {
        return new AsyncPromise<>(result.thenCompose(value -> {
            var next = new AsyncPromise<R>();
            transform.fun(value).processed(next);
            return next.result;
        }));
    }

    @Override public Promise<T> processed(Promise<? super T> target) {
        if (!(target instanceof CompletablePromise<? super T> completable))
            throw new IllegalArgumentException("The target promise cannot be completed");
        return onSuccess(completable::setResult).onError(completable::setError);
    }
}

package org.jetbrains.concurrency;

import com.intellij.util.Function;
import java.util.concurrent.*;
import java.util.function.Consumer;

public interface Promise<T> {
    enum State { PENDING, SUCCEEDED, REJECTED }

    <R> Promise<R> then(Function<? super T, ? extends R> transform);
    <R> Promise<R> thenAsync(Function<? super T, ? extends Promise<R>> transform);
    Promise<T> onSuccess(Consumer<? super T> handler);
    Promise<T> onError(Consumer<? super Throwable> handler);
    Promise<T> processed(Promise<? super T> target);
    Promise<T> onProcessed(Consumer<? super T> handler);
    State getState();
    T blockingGet(int timeout, TimeUnit unit) throws TimeoutException, ExecutionException;

    default T blockingGet(int timeout) throws TimeoutException, ExecutionException {
        return blockingGet(timeout, TimeUnit.MILLISECONDS);
    }

    default boolean isSucceeded() { return getState() == State.SUCCEEDED; }
}

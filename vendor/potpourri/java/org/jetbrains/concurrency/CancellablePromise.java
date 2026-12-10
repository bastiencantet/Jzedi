package org.jetbrains.concurrency;

import java.util.concurrent.Future;
import java.util.function.Consumer;

public interface CancellablePromise<T> extends Promise<T>, Future<T> {
    @Override CancellablePromise<T> onSuccess(Consumer<? super T> handler);
    @Override CancellablePromise<T> onError(Consumer<? super Throwable> handler);
    @Override CancellablePromise<T> onProcessed(Consumer<? super T> handler);
    void cancel();
}

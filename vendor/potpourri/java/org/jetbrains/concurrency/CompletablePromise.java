package org.jetbrains.concurrency;

public interface CompletablePromise<T> extends Promise<T> {
    void setResult(T value);
    boolean setError(Throwable failure);
}

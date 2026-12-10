package org.jetbrains.concurrency;

public final class Promises {
    private Promises() {}

    public static <T> Promise<T> resolvedPromise(T value) {
        var promise = new AsyncPromise<T>();
        promise.setResult(value);
        return promise;
    }

    public static <T> Promise<T> rejectedPromise() {
        return rejectedPromise(new IllegalStateException("Promise rejected"));
    }

    public static <T> Promise<T> rejectedPromise(Throwable error) {
        var promise = new AsyncPromise<T>();
        promise.setError(error);
        return promise;
    }
}

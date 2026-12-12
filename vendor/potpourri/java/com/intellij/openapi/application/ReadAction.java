package com.intellij.openapi.application;

import com.intellij.openapi.util.Ref;
import com.intellij.openapi.util.ThrowableComputable;
import com.intellij.util.ThrowableRunnable;

public final class ReadAction {
    private ReadAction() {}

    public static <E extends Throwable> void run(ThrowableRunnable<E> operation) throws E {
        runBlocking(operation);
    }

    public static <E extends Throwable> void runBlocking(ThrowableRunnable<E> operation) throws E {
        computeBlocking(() -> {
            operation.run();
            return null;
        });
    }

    public static <T, E extends Throwable> T compute(ThrowableComputable<T, E> operation) throws E {
        return computeBlocking(operation);
    }

    public static <T> NonBlockingReadAction<T> nonBlocking(java.util.concurrent.Callable<? extends T> operation) {
        return new DeferredReadAction<>(operation);
    }

    public static NonBlockingReadAction<Void> nonBlocking(Runnable operation) {
        java.util.Objects.requireNonNull(operation);
        return nonBlocking(() -> {
            operation.run();
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    public static <T, E extends Throwable> T computeBlocking(ThrowableComputable<T, E> operation) throws E {
        var result = new Ref<T>();
        var error = new Ref<Throwable>();
        ApplicationManager.getApplication().runReadAction(() -> {
            try {
                result.set(operation.compute());
            } catch (Throwable failure) {
                error.set(failure);
            }
        });
        if (!error.isNull()) throw (E) error.get();
        return result.get();
    }
}

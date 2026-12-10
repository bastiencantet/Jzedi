package com.intellij.util.io;

import java.util.concurrent.*;
import kotlin.coroutines.Continuation;

public final class CoroutinesKt {
    private CoroutinesKt() {}

    public static <T> Object await(CompletableFuture<T> task, Continuation<? super T> continuation) {
        return kotlinx.coroutines.future.FutureKt.await(task, continuation);
    }

    public static <T> Object await(Future<T> task, Continuation<? super T> continuation) {
        if (task instanceof CompletableFuture<T> stage) return await(stage, continuation);
        // Keep blocking Future implementations off Swing's event thread.
        return kotlinx.coroutines.InterruptibleKt.runInterruptible(kotlinx.coroutines.Dispatchers.getIO(), () -> {
            try {
                return task.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Interrupted while awaiting a future");
            } catch (ExecutionException failed) {
                if (failed.getCause() instanceof RuntimeException error) throw error;
                if (failed.getCause() instanceof Error error) throw error;
                throw new CompletionException(failed.getCause());
            }
        }, continuation);
    }
}

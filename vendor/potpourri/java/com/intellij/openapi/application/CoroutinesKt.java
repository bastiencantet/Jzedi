package com.intellij.openapi.application;

import java.util.concurrent.atomic.AtomicReference;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public final class CoroutinesKt {
    private CoroutinesKt() {}

    private static final class SwingDispatcher extends kotlinx.coroutines.CoroutineDispatcher {
        private static final SwingDispatcher QUEUED = new SwingDispatcher(false);
        private static final SwingDispatcher IMMEDIATE = new SwingDispatcher(true);
        private final boolean immediate;

        private SwingDispatcher(boolean immediate) { this.immediate = immediate; }

        @Override public boolean isDispatchNeeded(kotlin.coroutines.CoroutineContext context) {
            return !immediate || !javax.swing.SwingUtilities.isEventDispatchThread();
        }

        @Override public void dispatch(kotlin.coroutines.CoroutineContext context, Runnable block) {
            com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(block);
        }
    }

    public static kotlin.coroutines.CoroutineContext getEDT(kotlinx.coroutines.Dispatchers dispatchers) {
        return SwingDispatcher.QUEUED;
    }
    public static kotlin.coroutines.CoroutineContext getUI(kotlinx.coroutines.Dispatchers dispatchers) {
        // The Swing dispatcher queues on the EDT without entering a read or write action.
        return SwingDispatcher.QUEUED;
    }
    public static kotlin.coroutines.CoroutineContext getEdtImmediate(kotlinx.coroutines.Dispatchers dispatchers) {
        return SwingDispatcher.IMMEDIATE;
    }

    public static <T> Object readAction(Function0<? extends T> action, Continuation<? super T> continuation) {
        return ReadAction.computeBlocking(action::invoke);
    }

    public static <T> Object edtWriteAction(Function0<? extends T> action, Continuation<? super T> continuation) {
        return kotlinx.coroutines.BuildersKt.withContext(SwingDispatcher.IMMEDIATE,
            (scope, resumed) -> ActionsKt.runWriteAction(action), continuation);
    }

    public static <T> Object writeIntentReadAction(Function0<? extends T> action, Continuation<? super T> continuation) {
        // A write-intent action may enter a nested write. The JVM bridge uses one reentrant lock.
        return edtWriteAction(action, continuation);
    }

    private static final ReadAndWriteScope SCOPE = new ReadAndWriteScope() {
        public <T> ReadResult<T> writeAction(Function0<T> action) {
            return new ReadResult<>(null, java.util.Objects.requireNonNull(action));
        }
    };

    public static <T> Object constrainedReadAndWriteAction(ReadConstraint[] constraints,
            Function1<ReadAndWriteScope, ReadResult<T>> read, Continuation<? super T> continuation) {
        var app = (ApplicationManager) ApplicationManager.getApplication();
        var result = new AtomicReference<ReadResult<T>>();
        long[] observed = new long[1];
        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new com.intellij.openapi.progress.ProcessCanceledException();
            for (var constraint : constraints) constraint.prepare();
            app.runReadAction(() -> {
                observed[0] = app.revision();
                result.set(read.invoke(SCOPE));
            });
            var snapshot = result.get();
            if (snapshot.write == null) return snapshot.value;
            // Another writer may have invalidated the read while we released the shared lock.
            if (app.write(observed[0], () -> result.set(ReadResult.Companion.value(snapshot.write.invoke())))) {
                return result.get().value;
            }
        }
    }
}

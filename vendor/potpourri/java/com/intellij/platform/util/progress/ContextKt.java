package com.intellij.platform.util.progress;

import kotlin.coroutines.Continuation;
import kotlinx.coroutines.CoroutineScope;

public final class ContextKt {
    private ContextKt() {}

    public static Object internalCurrentStepAsSequential(int items, Continuation<?> continuation) {
        if (items <= 0) throw new IllegalArgumentException("Expected a positive step count");
        return new SequentialProgressReporterHandle() {
            private boolean closed;
            private int current;

            public SequentialProgressReporter getReporter() {
                return (end, title, action, next) -> {
                    if (closed) throw new IllegalStateException("Progress reporter is closed");
                    int target = end == -2 ? current : end == -1 ? current + 1 : end;
                    if (target < current || target > items) throw new IllegalArgumentException("Invalid step end");
                    current = target;
                    return StepsKt.indeterminateStep(title, action, next);
                };
            }

            public void close() { closed = true; }
        };
    }
    public static ProgressReporter0 getProgressReporter(CoroutineScope scope) {
        return (ProgressReporter0) scope.getCoroutineContext().get(ProgressReporter0.KEY);
    }
}

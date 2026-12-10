package com.intellij.platform.util.progress;

import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;

public interface SequentialProgressReporter {
    Object nextStep(int items, String title, Function2<?, ?, ?> action, Continuation<?> continuation);

    static Object nextStep$default(SequentialProgressReporter reporter, int items, String title,
                                   Function2<?, ?, ?> action, Continuation<?> continuation,
                                   int mask, Object marker) {
        return reporter.nextStep((mask & 1) == 0 ? items : -1, (mask & 2) == 0 ? title : null,
                                 action, continuation);
    }

    static Object indeterminateStep$default(SequentialProgressReporter reporter, String title,
                                            Function2<?, ?, ?> action, Continuation<?> continuation,
                                            int mask, Object marker) {
        return reporter.nextStep(-2, (mask & 1) == 0 ? title : null, action, continuation);
    }
}

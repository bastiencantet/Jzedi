package com.intellij.platform.util.progress;

import kotlinx.coroutines.CoroutineScope;

public final class ContextKt {
    private ContextKt() {}
    public static ProgressReporter0 getProgressReporter(CoroutineScope scope) {
        return (ProgressReporter0) scope.getCoroutineContext().get(ProgressReporter0.KEY);
    }
}

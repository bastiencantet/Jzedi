package com.intellij.platform.util.progress;

import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;
import kotlinx.coroutines.BuildersKt;

public final class StepsKt {
    private StepsKt() {}
    public static Object indeterminateStep(String title, Function2<?, ?, ?> action, Continuation<?> continuation) {
        return BuildersKt.withContext(new ProgressReporter0(title), action, continuation);
    }
}

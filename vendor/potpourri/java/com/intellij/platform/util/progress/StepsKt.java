package com.intellij.platform.util.progress;

import java.util.Collection;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.flow.FlowKt;

public final class StepsKt {
    private StepsKt() {}

    public static Object forEachWithProgress(Collection<?> values, Function2<?, ?, ?> action, Continuation<?> continuation) {
        return FlowKt.collect(FlowKt.asFlow(values), action, continuation);
    }

    public static Object indeterminateStep(String title, Function2<?, ?, ?> action, Continuation<?> continuation) {
        return BuildersKt.withContext(title == null ? kotlin.coroutines.EmptyCoroutineContext.INSTANCE
            : new ProgressReporter0(title), action, continuation);
    }
}

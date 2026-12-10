package com.intellij.platform.ide.progress;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.platform.util.progress.StepsKt;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;

public final class TasksKt {
    private TasksKt() {}
    public static Object withBackgroundProgress(Project project, String title, Function2<?, ?, ?> action,
                                                Continuation<?> continuation) {
        if (project != null && project.isDisposed()) throw new ProcessCanceledException();
        return StepsKt.indeterminateStep(title, action, continuation);
    }
}

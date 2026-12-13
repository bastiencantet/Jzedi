package com.intellij.platform.ide.progress;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.platform.util.progress.StepsKt;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;

public final class TasksKt {
    private TasksKt() {}
    public static Object runWithModalProgressBlocking(Project project, String title,
            Function2<kotlinx.coroutines.CoroutineScope, Continuation<Object>, Object> action) throws Throwable {
        if (project != null && project.isDisposed()) throw new ProcessCanceledException();
        var loader = new com.intellij.openapi.application.PluginLoaderContext(
            Thread.currentThread().getContextClassLoader());
        var context = loader.forModalProject(project);
        if (!java.awt.EventQueue.isDispatchThread())
            return kotlinx.coroutines.BuildersKt.runBlocking(context, action);

        // A suspended plugin may need Swing again before it can finish.
        var loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        var task = new java.util.concurrent.FutureTask<Object>(() -> loader.onModalWorker(() ->
                kotlinx.coroutines.BuildersKt.runBlocking(context, action))) {
            @Override protected void done() { java.awt.EventQueue.invokeLater(loop::exit); }
        };
        var worker = new Thread(task, "Plugin modal progress");
        worker.setDaemon(true);
        worker.start();
        if (!com.intellij.openapi.application.ServiceActionExecution.enterModalLoop(loop)) {
            task.cancel(true);
            throw new ProcessCanceledException();
        }
        try {
            return task.get();
        } catch (java.util.concurrent.ExecutionException failure) {
            throw failure.getCause();
        }
    }

    public static Object withBackgroundProgress(Project project, String title, boolean cancellable,
                                                Function2<?, ?, ?> action, Continuation<?> continuation) {
        return withBackgroundProgress(project, title, action, continuation);
    }

    public static Object withBackgroundProgress(Project project, String title, Function2<?, ?, ?> action,
                                                Continuation<?> continuation) {
        if (project != null && project.isDisposed()) throw new ProcessCanceledException();
        return StepsKt.indeterminateStep(title, action, continuation);
    }
}

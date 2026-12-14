package com.intellij.platform.ide.progress;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.TaskInfo;
import com.intellij.platform.util.progress.StepsKt;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;
import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.Job;
import potpourri.WindowPool;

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

    @SuppressWarnings("unchecked")
    public static Object withBackgroundProgress(Project project, String title, boolean cancellable,
                                                Function2<?, ?, ?> action, Continuation<?> continuation) {
        if (project != null && project.isDisposed()) throw new ProcessCanceledException();
        var owner = WindowPool.callerWindowOwner();
        if (owner == null) return StepsKt.indeterminateStep(title, action, continuation);
        var windowProject = WindowPool.windowProjectOf(owner);
        if (windowProject == null || (project != null && project != windowProject))
            throw new ProcessCanceledException();
        if (title == null) return StepsKt.indeterminateStep(null, action, continuation);

        return CoroutineScopeKt.coroutineScope((scope, result) -> {
            // Cancel this attempt while leaving the action's parent and peer work alive.
            var job = (Job) scope.getCoroutineContext().get(Job.Key);
            var indicator = new EmptyProgressIndicator() {
                @Override public void cancel() {
                    super.cancel();
                    job.cancel(new ProcessCanceledException());
                }
            };
            indicator.start();
            var finish = WindowPool.trackProgress(windowProject, new BackgroundProgress(title, cancellable),
                                                   indicator, () -> job.cancel(new ProcessCanceledException()));
            job.invokeOnCompletion(failure -> {
                try { indicator.stop(); }
                finally { finish.run(); }
                return Unit.INSTANCE;
            });
            if (!job.isActive() || WindowPool.windowProjectOf(owner) != windowProject)
                throw new ProcessCanceledException();
            return StepsKt.indeterminateStep(title, action, result);
        }, (Continuation<Object>) continuation);
    }

    public static Object withBackgroundProgress(Project project, String title, Function2<?, ?, ?> action,
                                                Continuation<?> continuation) {
        return withBackgroundProgress(project, title, true, action, continuation);
    }

    private record BackgroundProgress(String title, boolean cancellable) implements TaskInfo {
        @Override public String getTitle() { return title; }
        @Override public String getCancelText() { return "Cancel"; }
        @Override public String getCancelTooltipText() { return getCancelText(); }
        @Override public boolean isCancellable() { return cancellable; }
    }
}

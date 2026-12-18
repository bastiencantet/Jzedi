package com.intellij.openapi.progress;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.awt.Toolkit;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import javax.swing.SwingUtilities;

public final class ProgressManager {
    private static final ProgressManager INSTANCE = new ProgressManager();
    private final ThreadLocal<ProgressIndicator> active = new ThreadLocal<>();
    private final ThreadLocal<Boolean> nonCancelable = new ThreadLocal<>();

    private ProgressManager() {}

    public static ProgressManager getInstance() { return INSTANCE; }

    public ProgressIndicator getProgressIndicator() { return active.get(); }

    public static void checkCanceled() {
        if (INSTANCE.isInNonCancelableSection()) return;
        var indicator = INSTANCE.getProgressIndicator();
        if (indicator != null) indicator.checkCanceled();
        else if (Thread.currentThread().isInterrupted()) throw new ProcessCanceledException();
    }

    public <T> T runProcess(Computable<T> action, ProgressIndicator indicator) {
        var previous = active.get();
        if (indicator != null) active.set(indicator);
        try {
            checkCanceled();
            return action.compute();
        } finally {
            if (previous == null) active.remove();
            else active.set(previous);
        }
    }

    public void runProcess(Runnable action, ProgressIndicator indicator) {
        runProcess(() -> { action.run(); return null; }, indicator);
    }

    public boolean isInNonCancelableSection() { return Boolean.TRUE.equals(nonCancelable.get()); }

    public void executeNonCancelableSection(Runnable action) {
        computeInNonCancelableSection(() -> {
            action.run();
            return null;
        });
    }

    public <T, E extends Throwable> T computeInNonCancelableSection(
            com.intellij.openapi.util.ThrowableComputable<T, E> action) throws E {
        if (isInNonCancelableSection()) return action.compute();
        nonCancelable.set(true);
        try {
            return action.compute();
        } finally {
            nonCancelable.remove();
        }
    }

    public boolean runProcessWithProgressSynchronously(Runnable action, String title, boolean cancellable, Project project) {
        java.util.Objects.requireNonNull(action);
        try {
            run(new Task.Modal(project, title, cancellable) {
                @Override public void run(ProgressIndicator indicator) { action.run(); }
            });
            return true;
        } catch (ProcessCanceledException canceled) {
            return false;
        }
    }

    private record Outcome(boolean canceled, Throwable failure) {}

    public void run(Task task) {
        var indicator = new EmptyProgressIndicator();
        if (task instanceof Task.Backgroundable background) {
            runProcessWithProgressAsynchronously(background, indicator);
            return;
        }
        var completion = schedule(task, indicator);
        if (!completion.isDone() && SwingUtilities.isEventDispatchThread()
                && !potpourri.WindowPool.awaitModalProgress(task.getProject(), completion, indicator)) {
            var loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            completion.whenComplete((result, failure) -> SwingUtilities.invokeLater(loop::exit));
            if (!completion.isDone() && !loop.enter()) {
                indicator.cancel();
                throw new ProcessCanceledException();
            }
        }
        if (!completion.isDone() && indicator.isCanceled()) throw new ProcessCanceledException();
        var result = completion.join();
        var loader = Thread.currentThread().getContextClassLoader();
        Runnable callback = () -> withinLoader(loader, () -> deliver(loader, task, indicator, result));
        if (SwingUtilities.isEventDispatchThread()) callback.run();
        else {
            try {
                SwingUtilities.invokeAndWait(callback);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new ProcessCanceledException(stopped);
            } catch (InvocationTargetException failure) {
                throw new IllegalStateException("Progress completion failed", failure.getCause());
            }
        }
        if (result.canceled() || indicator.isCanceled()) throw new ProcessCanceledException();
        if (result.failure() != null) throw new IllegalStateException("Progress task failed", result.failure());
    }

    public void runProcessWithProgressAsynchronously(Task.Backgroundable task, ProgressIndicator indicator) {
        var loader = Thread.currentThread().getContextClassLoader();
        schedule(task, indicator).thenAccept(outcome ->
            SwingUtilities.invokeLater(() -> withinLoader(loader, () -> deliver(loader, task, indicator, outcome))));
    }

    private CompletableFuture<Outcome> schedule(Task task, ProgressIndicator indicator) {
        var loader = Thread.currentThread().getContextClassLoader();
        var project = task.getProject();
        if (project != null && project.isDisposed()) return CompletableFuture.completedFuture(new Outcome(true, null));
        var completion = new CompletableFuture<Outcome>();
        var finish = potpourri.WindowPool.trackProgress(project, task, indicator,
                () -> completion.complete(new Outcome(true, null)));
        if (completion.isDone()) return completion;
        try {
            AppExecutorUtil.getAppExecutorService().execute(() -> withinLoader(loader, () -> {
                Throwable error = null;
                boolean canceled = false;
                try {
                    indicator.checkCanceled();
                    if (!indicator.isRunning()) indicator.start();
                    runProcess(() -> task.run(indicator), indicator);
                    canceled = indicator.isCanceled();
                } catch (CancellationException ignored) {
                    canceled = true;
                } catch (Throwable failure) {
                    error = failure;
                } finally {
                    try {
                        indicator.stop();
                    } catch (Throwable failure) {
                        if (error == null) error = failure;
                        else if (error != failure) error.addSuppressed(failure);
                    } finally {
                        try {
                            finish.run();
                        } finally {
                            completion.complete(new Outcome(canceled, error));
                        }
                    }
                }
            }));
        } catch (RuntimeException failure) {
            finish.run();
            completion.completeExceptionally(failure);
            throw failure;
        }
        return completion;
    }

    private void deliver(ClassLoader owner, Task task, ProgressIndicator indicator, Outcome outcome) {
        var project = task.getProject();
        // Tasks without a project still belong to the window that scheduled them.
        if (potpourri.WindowPool.isWindowDisposed(owner) || (project != null && project.isDisposed())) return;
        try {
            if (outcome.failure() != null) task.onThrowable(outcome.failure());
            else if (outcome.canceled() || indicator.isCanceled()) task.onCancel();
            else task.onSuccess();
        } finally {
            task.onFinished();
        }
    }

    private static void withinLoader(ClassLoader loader, Runnable action) {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        try { action.run(); }
        finally { thread.setContextClassLoader(previous); }
    }
}

package com.intellij.ide.startup;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.startup.StartupManager;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlinx.coroutines.CompletableJob;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.JobKt;

public abstract class StartupManagerEx extends StartupManager {
    public static final Companion Companion = new Companion();
    public static final class Companion {
        private Companion() {}
        public StartupManagerEx getInstanceEx(Project project) { return StartupManagerEx.getInstanceEx(project); }
    }

    public static StartupManagerEx getInstanceEx(Project project) { return (StartupManagerEx) getInstance(project); }
    public abstract boolean startupActivityPassed();
    public abstract Object waitForInitProjectActivities(String name, Continuation<? super Unit> continuation);

    /** Queues callbacks for the owning project. Only explicitly registered callbacks are executed. */
    public static final class Local extends StartupManagerEx implements Disposable {
        private final Project project;
        private final Application application;
        private final ArrayDeque<Runnable> startup = new ArrayDeque<>();
        private final ArrayDeque<Runnable> post = new ArrayDeque<>();
        private final ArrayDeque<Runnable> after = new ArrayDeque<>();
        private boolean initialized;
        private boolean scheduled;
        private boolean started;
        private boolean completed;
        private volatile boolean retired;
        private CompletableJob completion;

        public Local(Project project) {
            this.project = Objects.requireNonNull(project);
            application = ApplicationManager.getApplication();
            var projects = ProjectManager.getInstanceIfCreated();
            if (project.isDisposed()) dispose();
            else if (projects == null || !projects.observeInitialization(project, this::ready, this::dispose)) ready();
        }

        private synchronized void ready() {
            if (retired) return;
            initialized = true;
            schedule();
        }
        private void schedule() {
            if (!scheduled && initialized) {
                scheduled = true;
                application.invokeLater(this::drain);
            }
        }

        private synchronized void submit(ArrayDeque<Runnable> queue, Runnable callback) {
            Objects.requireNonNull(callback);
            if (retired || project.isDisposed() || application.isDisposed()) return;
            queue.addLast(callback);
            schedule();
        }
        private void drain() {
            Throwable failure = null;
            for (int count = 0; ; count++) {
                if (retired || application.isDisposed() || project.isDisposed()) {
                    dispose();
                    break;
                }
                if (count == 256) {
                    application.invokeLater(this::drain);
                    break;
                }
                Runnable callback;
                CompletableJob finished;
                synchronized (this) {
                    if (retired) break;
                    callback = startup.pollFirst();
                    if (callback == null) {
                        started = true;
                        callback = post.pollFirst();
                    }
                    if (callback == null) callback = after.pollFirst();
                    if (callback == null) {
                        completed = true;
                        scheduled = false;
                    }
                    finished = callback == null ? completion : null;
                }
                if (finished != null) finished.complete();
                if (callback == null) break;
                try { callback.run(); }
                catch (RuntimeException | Error cause) {
                    if (failure == null) failure = cause;
                    else if (failure != cause) failure.addSuppressed(cause);
                }
            }
            if (failure instanceof RuntimeException error) throw error;
            if (failure instanceof Error error) throw error;
        }

        @Override public void registerStartupActivity(Runnable task) { submit(startup, task); }
        @Override public void registerPostStartupActivity(Runnable task) { submit(post, task); }
        @Override public void runAfterOpened(Runnable task) { submit(after, task); }
        @Override public void runWhenProjectIsInitialized(Runnable task) { submit(after, task); }
        @Override public synchronized boolean startupActivityPassed() { return started && !retired; }
        @Override public synchronized boolean postStartupActivityPassed() { return completed && !retired; }
        @Override public synchronized Job getAllActivitiesPassedFuture() {
            if (completion == null) {
                completion = JobKt.Job(null);
                if (retired) completion.cancel(new CancellationException("Project closed before initialization"));
                else if (completed) completion.complete();
            }
            return completion;
        }
        @Override public Object waitForInitProjectActivities(String name, Continuation<? super Unit> continuation) {
            return getAllActivitiesPassedFuture().join(continuation);
        }

        public boolean isRetired() { return retired; }

        @Override public void dispose() {
            CompletableJob pending;
            synchronized (this) {
                if (retired) return;
                retired = true;
                startup.clear();
                post.clear();
                after.clear();
                pending = completion;
            }
            if (pending != null && pending.isActive()) pending.cancel(new CancellationException("Project closed"));
        }
    }
}

package com.intellij.openapi.progress;

import com.intellij.openapi.project.Project;
import java.util.Objects;

public abstract class Task implements TaskInfo {
    private final Project project;
    private final String title;
    private final boolean cancellable;

    protected Task(Project project, String title, boolean cancellable) {
        this.project = project;
        this.title = Objects.requireNonNull(title);
        this.cancellable = cancellable;
    }

    public abstract void run(ProgressIndicator indicator);

    public Project getProject() { return project; }
    @Override public String getTitle() { return title; }
    @Override public String getCancelText() { return "Cancel"; }
    @Override public String getCancelTooltipText() { return getCancelText(); }
    @Override public boolean isCancellable() { return cancellable; }

    public final void queue() { ProgressManager.getInstance().run(this); }

    public void onCancel() {}
    public void onSuccess() {}
    public void onThrowable(Throwable error) {
        potpourri.WindowPool.reportLoggedError("Background task failed", error);
    }
    public void onFinished() {}

    public abstract static class Backgroundable extends Task implements PerformInBackgroundOption {
        private final PerformInBackgroundOption background;

        public Backgroundable(Project project, String title) { this(project, title, true); }
        public Backgroundable(Project project, String title, boolean cancellable) {
            this(project, title, cancellable, ALWAYS_BACKGROUND);
        }
        public Backgroundable(Project project, String title, boolean cancellable,
                              PerformInBackgroundOption background) {
            super(project, title, cancellable);
            this.background = background == null ? ALWAYS_BACKGROUND : background;
        }
        @Override public boolean shouldStartInBackground() { return background.shouldStartInBackground(); }
        @Override public void processSentToBackground() { background.processSentToBackground(); }
    }

    public abstract static class Modal extends Task {
        public Modal(Project project, String title, boolean cancellable) {
            super(project, title, cancellable);
        }
    }
}

package com.intellij.openapi.project;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.util.messages.Topic;

/** Snapshot workers never run a background project indexing phase. */
public class DumbService {
    public static final Topic<DumbModeListener> DUMB_MODE =
            new Topic<>(DumbModeListener.class, Topic.BroadcastDirection.NONE);

    public interface DumbModeListener {
        default void enteredDumbMode() {}
        default void exitDumbMode() {}
    }

    public static final Companion Companion = new Companion();
    public static final class Companion {
        private Companion() {}
        public boolean isDumb(Project project) { return DumbService.isDumb(project); }
        public DumbService getInstance(Project project) { return DumbService.getInstance(project); }
    }

    private final Project project;
    private DumbService(Project project) { this.project = project; }
    public Project getProject() { return project; }
    public static DumbService getInstance(Project project) { return project.getService(DumbService.class); }
    public static boolean isDumb(Project project) { return getInstance(project).isDumb(); }
    public boolean isDumb() { return false; }
    public com.intellij.openapi.util.ModificationTracker getModificationTracker() {
        return com.intellij.openapi.util.ModificationTracker.NEVER_CHANGED;
    }
    public void runWhenSmart(Runnable action) {
        if (!project.isDisposed()) action.run();
    }
    public void smartInvokeLater(Runnable action) {
        ApplicationManager.getApplication().invokeLater(() -> runWhenSmart(action));
    }
}

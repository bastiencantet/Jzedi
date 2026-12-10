package com.intellij.openapi.project;

import com.intellij.openapi.application.ApplicationManager;

/** Snapshot workers never run a background project indexing phase. */
public class DumbService {
    private final Project project;
    private DumbService(Project project) { this.project = project; }
    public static DumbService getInstance(Project project) { return project.getService(DumbService.class); }
    public static boolean isDumb(Project project) { return getInstance(project).isDumb(); }
    public boolean isDumb() { return false; }
    public void runWhenSmart(Runnable action) {
        if (!project.isDisposed()) action.run();
    }
    public void smartInvokeLater(Runnable action) {
        ApplicationManager.getApplication().invokeLater(() -> runWhenSmart(action));
    }
}

package com.intellij.codeInsight.daemon;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.util.SimpleModificationTracker;

/** Tracks invalidations of the project analysis shown by bridge windows. */
public final class DaemonCodeAnalyzer implements ModificationTracker {
    private final Project project;
    private final SimpleModificationTracker changes = new SimpleModificationTracker();

    private DaemonCodeAnalyzer(Project project) { this.project = project; }
    public static DaemonCodeAnalyzer getInstance(Project project) {
        return project.getService(DaemonCodeAnalyzer.class);
    }

    public void restart() {
        if (project.isDisposed()) return;
        changes.incModificationCount();
        potpourri.WindowPool.uiChangeNotifier().run();
    }

    @Override public long getModificationCount() { return changes.getModificationCount(); }
}
